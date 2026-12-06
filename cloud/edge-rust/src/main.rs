//! Single-core, zero-dependency runnable PulseNet edge payload server.
//!
//! Runs in portable socket mode by default and prints compact slab memory metrics
//! alongside the configured IPv6 AnyIP prefix. For bare-metal `AF_XDP` + `smoltcp`
//! kernel-bypass deployment, run `scripts/setup-ipv6-anyip-afxdp.sh` first.

use pulsenet_edge_rust::{
    build_http_headers, parse_http_request_head, ConnSlabTable, EdgeRoute, Ipv6AnyIpRange,
    RotatingPayloadSlab, FLAG_DOWNLOAD, FLAG_UPLOAD,
};
use std::env;
use std::io::{Read, Write};
use std::net::{Ipv6Addr, TcpListener, TcpStream};
use std::time::Duration;

fn main() -> std::io::Result<()> {
    let bind_addr = env::var("PULSENET_EDGE_BIND").unwrap_or_else(|_| "127.0.0.1:9090".to_string());
    let max_slots: usize = env::var("PULSENET_EDGE_MAX_SLOTS")
        .ok()
        .and_then(|v| v.parse().ok())
        .unwrap_or(65_536);
    let anyip_prefix: Ipv6Addr = env::var("PULSENET_ANYIP_PREFIX")
        .ok()
        .and_then(|v| v.parse().ok())
        .unwrap_or_else(|| "2001:db8:cafe::".parse().unwrap());

    let mut slab_table = ConnSlabTable::with_capacity(max_slots);
    let payload_slab = RotatingPayloadSlab::new(2 * 1024 * 1024, 0x5055_4C53_454E_4554);
    let anyip = Ipv6AnyIpRange::from_prefix(anyip_prefix);

    println!(
        "{{\"event\":\"pulsenet_edge_rust_started\",\"bind\":\"{}\",\"maxSlots\":{},\"slotBytes\":{},\"slotTableBytes\":{},\"payloadSlabBytes\":{},\"sampleAnyIp16M\":\"{}\"}}",
        bind_addr,
        slab_table.capacity(),
        core::mem::size_of::<pulsenet_edge_rust::ConnSlot>(),
        slab_table.slot_table_bytes(),
        payload_slab.len(),
        anyip.address_for_endpoint(16_000_000)
    );

    let listener = TcpListener::bind(&bind_addr)?;
    let mut tick: u16 = 0;

    for incoming in listener.incoming() {
        let Ok(mut stream) = incoming else {
            continue;
        };
        tick = tick.wrapping_add(1);
        let _ = stream.set_nodelay(true);
        let _ = stream.set_read_timeout(Some(Duration::from_secs(5)));
        let _ = stream.set_write_timeout(Some(Duration::from_secs(10)));

        let Some(slot_idx) = slab_table.acquire(FLAG_DOWNLOAD, 0, tick) else {
            let body = b"{\"error\":\"Edge slab capacity reached\"}";
            let head = build_http_headers("503 Service Unavailable", "application/json", body.len());
            let _ = stream.write_all(head.as_bytes());
            let _ = stream.write_all(body);
            continue;
        };

        handle_connection(&mut stream, &mut slab_table, slot_idx, &payload_slab);
        slab_table.release(slot_idx);
    }

    Ok(())
}

fn handle_connection(
    stream: &mut TcpStream,
    slab_table: &mut ConnSlabTable,
    slot_idx: usize,
    payload_slab: &RotatingPayloadSlab,
) {
    let mut header_buf = [0u8; 4096];
    let Ok(read_bytes) = stream.read(&mut header_buf) else {
        return;
    };
    if read_bytes == 0 {
        return;
    }

    let head_str = String::from_utf8_lossy(&header_buf[..read_bytes]);
    let route = parse_http_request_head(&head_str);

    match route {
        EdgeRoute::Ping => {
            let body = b"{\"status\":\"ok\",\"edge\":\"pulsenet-rust-slab\"}";
            let head = build_http_headers("200 OK", "application/json", body.len());
            let _ = stream.write_all(head.as_bytes());
            let _ = stream.write_all(body);
        }
        EdgeRoute::Download { bytes } => {
            if let Some(slot) = slab_table.get_mut(slot_idx) {
                slot.flags |= FLAG_DOWNLOAD;
                slot.remaining_bytes = bytes as u32;
            }
            let head = build_http_headers("200 OK", "application/octet-stream", bytes);
            if stream.write_all(head.as_bytes()).is_err() {
                return;
            }
            let mut remaining = bytes;
            let mut offset = slab_table
                .get(slot_idx)
                .map(|s| s.slab_offset as usize)
                .unwrap_or(0);
            while remaining > 0 {
                let chunk = payload_slab.slice(offset, remaining.min(65_536));
                if stream.write_all(chunk).is_err() {
                    break;
                }
                remaining -= chunk.len();
                offset = offset.wrapping_add(chunk.len() + 257);
            }
        }
        EdgeRoute::Upload { content_length } => {
            if let Some(slot) = slab_table.get_mut(slot_idx) {
                slot.flags |= FLAG_UPLOAD;
                slot.remaining_bytes = content_length as u32;
            }
            let header_end = head_str
                .find("\r\n\r\n")
                .map(|idx| idx + 4)
                .unwrap_or(read_bytes);
            let mut received = read_bytes.saturating_sub(header_end);
            let mut drain = [0u8; 65_536];
            while received < content_length {
                match stream.read(&mut drain) {
                    Ok(0) | Err(_) => break,
                    Ok(n) => received += n,
                }
            }
            let body = format!("{{\"receivedBytes\":{received}}}");
            let head = build_http_headers("200 OK", "application/json", body.len());
            let _ = stream.write_all(head.as_bytes());
            let _ = stream.write_all(body.as_bytes());
        }
        EdgeRoute::Metrics => {
            let body = format!(
                "{{\"activeSlots\":{},\"capacity\":{},\"slotBytes\":{},\"slotTableBytes\":{},\"payloadSlabBytes\":{}}}",
                slab_table.active_count(),
                slab_table.capacity(),
                core::mem::size_of::<pulsenet_edge_rust::ConnSlot>(),
                slab_table.slot_table_bytes(),
                payload_slab.len()
            );
            let head = build_http_headers("200 OK", "application/json", body.len());
            let _ = stream.write_all(head.as_bytes());
            let _ = stream.write_all(body.as_bytes());
        }
        EdgeRoute::NotFound => {
            let body = b"{\"error\":\"Not found\"}";
            let head = build_http_headers("404 Not Found", "application/json", body.len());
            let _ = stream.write_all(head.as_bytes());
            let _ = stream.write_all(body);
        }
    }
}
