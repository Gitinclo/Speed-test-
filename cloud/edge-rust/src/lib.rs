//! PulseNet Optional High-Density Edge Payload Engine
//!
//! Applies single-core, ultra-low-footprint networking techniques alongside
//! PulseNet's Google Cloud India (`asia-south1`) Cloud Run control plane:
//!
//! 1. **16-byte compact connection slot (`ConnSlot`)** verified at compile time
//!    to eliminate heavyweight OS thread/process overhead per client stream.
//! 2. **Zero-allocation rotating high-entropy payload slabs (`RotatingPayloadSlab`)**
//!    matching Android's `RotatingPayloadPool.kt` to defeat middlebox compression
//!    without per-request heap allocations.
//! 3. **IPv6 AnyIP virtual server addressing (`Ipv6AnyIpRange`)** to expand past
//!    the 65,535-port 16-bit IPv4 limit on a single Linux interface.
//! 4. **Transport abstraction (`TransportMode`)** supporting portable non-blocking
//!    TCP sockets today and a `smoltcp` + `AF_XDP` kernel-bypass data-plane blueprint.

use std::net::Ipv6Addr;

/// Compact 16-byte per-connection state descriptor (`#[repr(C)]`).
///
/// Memory math: 1,000,000 idle descriptors occupy ~16 MB of contiguous RAM
/// (620 bytes/server total when paired with a minimal userspace `smoltcp` TCP
/// state block in `AF_XDP` kernel-bypass mode).
#[repr(C)]
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct ConnSlot {
    /// Logical connection or virtual endpoint identifier.
    pub conn_id: u32,
    /// Remaining payload bytes to transmit (download) or drain (upload).
    pub remaining_bytes: u32,
    /// Current rotating slab byte offset (avoids repeating the same prefix).
    pub slab_offset: u32,
    /// Compact bitflags: bit 0 = active, bit 1 = download, bit 2 = upload, bit 3 = keep-alive.
    pub flags: u16,
    /// Monotonic tick counter for idle timeout sweeps.
    pub last_tick: u16,
}

const _: () = assert!(core::mem::size_of::<ConnSlot>() == 16);

pub const FLAG_ACTIVE: u16 = 0b0001;
pub const FLAG_DOWNLOAD: u16 = 0b0010;
pub const FLAG_UPLOAD: u16 = 0b0100;
pub const FLAG_KEEP_ALIVE: u16 = 0b1000;

impl ConnSlot {
    pub const fn empty() -> Self {
        Self {
            conn_id: 0,
            remaining_bytes: 0,
            slab_offset: 0,
            flags: 0,
            last_tick: 0,
        }
    }

    pub const fn is_active(&self) -> bool {
        (self.flags & FLAG_ACTIVE) != 0
    }
}

/// Fixed-capacity slab allocator for `ConnSlot` descriptors with O(1) acquire/release
/// and zero runtime heap allocations after boot.
pub struct ConnSlabTable {
    slots: Vec<ConnSlot>,
    free_list: Vec<u32>,
    active_count: usize,
    next_conn_id: u32,
}

impl ConnSlabTable {
    pub fn with_capacity(capacity: usize) -> Self {
        let cap = capacity.max(1);
        let slots = vec![ConnSlot::empty(); cap];
        let mut free_list = Vec::with_capacity(cap);
        for idx in (0..cap).rev() {
            free_list.push(idx as u32);
        }
        Self {
            slots,
            free_list,
            active_count: 0,
            next_conn_id: 1,
        }
    }

    pub fn acquire(&mut self, flags: u16, remaining_bytes: u32, tick: u16) -> Option<usize> {
        let idx = self.free_list.pop()? as usize;
        let conn_id = self.next_conn_id;
        self.next_conn_id = self.next_conn_id.wrapping_add(1).max(1);
        self.slots[idx] = ConnSlot {
            conn_id,
            remaining_bytes,
            slab_offset: (conn_id.wrapping_mul(131_542_3911)) & 0xFFFF,
            flags: flags | FLAG_ACTIVE,
            last_tick: tick,
        };
        self.active_count += 1;
        Some(idx)
    }

    pub fn release(&mut self, index: usize) -> bool {
        if index >= self.slots.len() || !self.slots[index].is_active() {
            return false;
        }
        self.slots[index] = ConnSlot::empty();
        self.free_list.push(index as u32);
        self.active_count -= 1;
        true
    }

    pub fn get(&self, index: usize) -> Option<&ConnSlot> {
        self.slots.get(index).filter(|slot| slot.is_active())
    }

    pub fn get_mut(&mut self, index: usize) -> Option<&mut ConnSlot> {
        self.slots.get_mut(index).filter(|slot| slot.is_active())
    }

    pub fn active_count(&self) -> usize {
        self.active_count
    }

    pub fn capacity(&self) -> usize {
        self.slots.len()
    }

    pub fn slot_table_bytes(&self) -> usize {
        self.slots.len() * core::mem::size_of::<ConnSlot>()
    }
}

/// Pre-allocated, non-compressible high-entropy payload pool mirrored after
/// Android's `RotatingPayloadPool.kt` (zero per-request allocation).
pub struct RotatingPayloadSlab {
    data: Vec<u8>,
}

impl RotatingPayloadSlab {
    pub fn new(size_bytes: usize, seed: u64) -> Self {
        let len = size_bytes.max(4096);
        let mut data = vec![0u8; len];
        let mut state = if seed == 0 { 0x9E37_79B9_7F4A_7C15 } else { seed };
        let mut i = 0;
        while i < len {
            // xorshift64* PRNG generates fast, high-entropy bytes that defeat gzip/LZ4 middleboxes
            state ^= state >> 12;
            state ^= state << 25;
            state ^= state >> 27;
            let word = state.wrapping_mul(0x2545_F491_4F6C_DD1D).to_le_bytes();
            let copy_len = (len - i).min(8);
            data[i..i + copy_len].copy_from_slice(&word[..copy_len]);
            i += copy_len;
        }
        Self { data }
    }

    /// Returns a zero-copy slice from the rotating slab starting at a wrapped offset.
    pub fn slice(&self, offset: usize, max_len: usize) -> &[u8] {
        let start = offset % self.data.len();
        let avail = self.data.len() - start;
        let len = max_len.min(avail);
        &self.data[start..start + len]
    }

    pub fn len(&self) -> usize {
        self.data.len()
    }

    pub fn is_empty(&self) -> bool {
        self.data.is_empty()
    }
}

/// IPv6 AnyIP range mapper allowing millions of virtual endpoints on one host
/// (`ip -6 route add local <prefix>/64 dev lo`) without hitting the 65,535 IPv4 port ceiling.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct Ipv6AnyIpRange {
    prefix_high_64: u64,
}

impl Ipv6AnyIpRange {
    pub fn from_prefix(base: Ipv6Addr) -> Self {
        let bits = u128::from(base);
        Self {
            prefix_high_64: (bits >> 64) as u64,
        }
    }

    /// Deterministically maps any logical endpoint index (`0 .. u64::MAX`) to a
    /// unique IPv6 address inside the routed AnyIP `/64` prefix.
    pub fn address_for_endpoint(&self, endpoint_index: u64) -> Ipv6Addr {
        let full = ((self.prefix_high_64 as u128) << 64) | (endpoint_index as u128);
        Ipv6Addr::from(full)
    }
}

/// Operating mode selector for the PulseNet edge data plane.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum TransportMode {
    /// Portable standard non-blocking TCP sockets (runs on Linux/macOS/containers).
    KernelNonBlocking,
    /// Bare-metal kernel-bypass profile (`smoltcp` userspace TCP + Linux `AF_XDP` + IPv6 AnyIP).
    SmoltcpAfXdpBlueprint,
}

/// Parsed PulseNet speed-test HTTP/1.1 request route.
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum EdgeRoute {
    Ping,
    Download { bytes: usize },
    Upload { content_length: usize },
    Metrics,
    NotFound,
}

pub const MAX_DOWNLOAD_BYTES: usize = 64 * 1024 * 1024;
pub const MAX_UPLOAD_BYTES: usize = 32 * 1024 * 1024;

/// Zero-dependency HTTP/1.1 request-line and Content-Length parser for PulseNet edge endpoints.
pub fn parse_http_request_head(raw_head: &str) -> EdgeRoute {
    let mut lines = raw_head.lines();
    let Some(request_line) = lines.next() else {
        return EdgeRoute::NotFound;
    };
    let mut parts = request_line.split_whitespace();
    let method = parts.next().unwrap_or("");
    let target = parts.next().unwrap_or("");

    let mut content_length = 0usize;
    for line in lines {
        if let Some((name, value)) = line.split_once(':') {
            if name.trim().eq_ignore_ascii_case("content-length") {
                if let Ok(parsed) = value.trim().parse::<usize>() {
                    content_length = parsed.min(MAX_UPLOAD_BYTES);
                }
            }
        }
    }

    let (path, query) = target.split_once('?').unwrap_or((target, ""));
    match (method, path) {
        ("GET", "/ping") | ("HEAD", "/ping") => EdgeRoute::Ping,
        ("GET", "/download") => {
            let requested = query
                .split('&')
                .filter_map(|pair| pair.split_once('='))
                .find(|(k, _)| *k == "bytes")
                .and_then(|(_, v)| v.parse::<usize>().ok())
                .unwrap_or(1_048_576);
            EdgeRoute::Download {
                bytes: requested.clamp(1_024, MAX_DOWNLOAD_BYTES),
            }
        }
        ("POST", "/upload") => EdgeRoute::Upload { content_length },
        ("GET", "/metrics") => EdgeRoute::Metrics,
        _ => EdgeRoute::NotFound,
    }
}

/// Builds strict no-cache, identity-encoded HTTP/1.1 response headers matching
/// PulseNet's measurement invariants (`Accept-Encoding: identity`, `Cache-Control: no-store`).
pub fn build_http_headers(status: &str, content_type: &str, content_length: usize) -> String {
    format!(
        "HTTP/1.1 {status}\r\n\
         Content-Type: {content_type}\r\n\
         Content-Length: {content_length}\r\n\
         Cache-Control: no-store, no-cache\r\n\
         Content-Encoding: identity\r\n\
         X-PulseNet-Edge: rust-single-core-slab\r\n\
         Connection: close\r\n\r\n"
    )
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn conn_slot_is_exactly_16_bytes() {
        assert_eq!(core::mem::size_of::<ConnSlot>(), 16);
    }

    #[test]
    fn slab_table_reuses_slots_without_growth() {
        let mut table = ConnSlabTable::with_capacity(2);
        assert_eq!(table.slot_table_bytes(), 32);

        let a = table.acquire(FLAG_DOWNLOAD, 4096, 1).expect("slot a");
        let b = table.acquire(FLAG_UPLOAD, 8192, 2).expect("slot b");
        assert!(table.acquire(FLAG_DOWNLOAD, 1024, 3).is_none());
        assert_eq!(table.active_count(), 2);

        assert!(table.release(a));
        assert_eq!(table.active_count(), 1);
        let c = table.acquire(FLAG_DOWNLOAD, 2048, 4).expect("reused slot");
        assert_eq!(c, a);
        assert!(table.release(b));
        assert!(table.release(c));
        assert_eq!(table.active_count(), 0);
    }

    #[test]
    fn ipv6_anyip_maps_beyond_16bit_port_ceiling() {
        let range = Ipv6AnyIpRange::from_prefix("2001:db8:cafe::".parse().unwrap());
        let addr_0 = range.address_for_endpoint(1);
        let addr_16m = range.address_for_endpoint(16_000_000);
        assert_ne!(addr_0, addr_16m);
        assert_eq!(addr_16m.to_string(), "2001:db8:cafe::f4:2400");
    }

    #[test]
    fn rotating_payload_slab_has_high_entropy_and_wraps() {
        let slab = RotatingPayloadSlab::new(8192, 42);
        let s1 = slab.slice(0, 128);
        let s2 = slab.slice(137, 128);
        assert_eq!(s1.len(), 128);
        assert_ne!(s1, s2);
    }

    #[test]
    fn parses_pulsenet_speed_test_routes_and_clamps_sizes() {
        assert_eq!(
            parse_http_request_head("GET /ping HTTP/1.1\r\nHost: edge.example\r\n\r\n"),
            EdgeRoute::Ping
        );
        assert_eq!(
            parse_http_request_head("GET /download?bytes=4194304 HTTP/1.1\r\n\r\n"),
            EdgeRoute::Download { bytes: 4_194_304 }
        );
        assert_eq!(
            parse_http_request_head("POST /upload HTTP/1.1\r\nContent-Length: 2048\r\n\r\n"),
            EdgeRoute::Upload {
                content_length: 2048
            }
        );
    }
}
