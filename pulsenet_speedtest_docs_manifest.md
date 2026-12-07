# PulseNet High-Accuracy Internet Speed Test — Documentation Manifest & Pruning Plan

This manifest governs repository cleanup and documentation organization for **PulseNet** (`com.aistudio.pulsenet.kxwrmq` / `https://github.com/Gitinclo/Speed-test-`):

- **Removal Audit:** Prunes **47 unrelated RPG/cultivation files** (44 root Markdown files + 3 `.github/` templates) whenever present in any repository clone or branch.
- **Retained Core Suite:** Preserves all active software engineering, SRE, security, legal, Android, Cloud Control Plane, Terraform IaC, and existing 25-domain documentation files.
- **525 PulseNet Specifications & Automation Files:** Documents and tracks all **509 domain-specific Markdown specifications** across 12 folders (`docs/01-measurement-physics/` through `docs/12-runbooks-adrs/`), **5 GitHub Issue templates**, **2 Pull Request templates**, and **9 GitHub Actions workflows**.

---

## 1. Removal Audit (47 Unrelated RPG / Cultivation Files to Delete)

Remove these files from the repository root and `.github/` templates if present:

```text
ALCHEMY_AND_PILLS.md
ARTIFACT_FORGING.md
ASCENSION_PROTOCOL.md
AUCTION_HOUSE_MECHANICS.md
BALANCE_PHILOSOPHY.md
BEAST_COMPENDIUM.md
BLOODLINE_INHERITANCE.md
BREAKTHROUGH_MECHANICS.md
CALAMITIES_AND_EXTINCTIONS.md
COMBAT_FORMULAS.md
COSMOLOGY.md
CREATION_MYTH.md
DAMAGE_TAXONOMY.md
DEMONIC_VS_RIGHTEOUS_PATHS.md
DUAL_CULTIVATION_AND_BONDS.md
FACTION_DIPLOMACY.md
FORBIDDEN_TECHNIQUES.md
FORMATION_ARRAYS.md
Four-Path Cultivation.md
HEAVENLY_LAWS.md
HERBOLOGY_INDEX.md
in-game- economy -marketplace.md
KARMA_AND_DAO.md
LANGUAGE_AND_RUNES.md
LORE.md
MERIDIAN_SYSTEM.md
MIND_DEMONS.md
PHYSIQUES.md
POCKET_REALMS_AND_GROTTOES.md
QI_ECONOMY.md
REALMS_AND_TIERS.md
RELICS_AND_TREASURES.md
REPUTATION_SYSTEM.md
RNG_AND_SEEDING.md
SECLUSION_AND_MEDITATION.md
SECT_HIERARCHY.md
SIMULATION_TICK_LOOP.md
SOUL_IMPRINTING.md
SPIRIT_ROOTS.md
TALISMAN_INSCRIPTION.md
TECHNIQUE_SYNERGIES.md
TIMELINE_OF_ERAS.md
TRIBULATION_SYSTEM.md
WORLD_GEOGRAPHY.md
.github/ISSUE_TEMPLATE/balance_feedback.md
.github/ISSUE_TEMPLATE/lore_inconsistency.md
.github/PULL_REQUEST_TEMPLATE/lore_addition.md
```

---

## 2. Retained Core Engineering, SRE, Security & Legal Docs (155 Files)

Retain all core engineering, architecture, SRE, QA, security, privacy, and legal documentation—plus PulseNet's active Android codebase (`app/`), Cloud Control Plane (`cloud/`), Terraform IaC (`infra/`), and preserved 25-domain reference library (`docs/01_core_and_architecture/`–`docs/25_product_strategy_and_monetization/`):

- **Core & Governance:** `README.md`, `ARCHITECTURE.md`, `CONTRIBUTING.md`, `CHANGELOG.md`, `GOVERNANCE.md`, `ROADMAP.md`, `SUPPORT.md`, `VISION.md`, `MANIFESTO.md`, `PHILOSOPHY.md`, `PRINCIPLES.md`, `AUTHORS.md`, `MAINTAINERS.md`, `CREDITS.md`, `ACKNOWLEDGMENTS.md`, `ONBOARDING.md`, `STYLE_GUIDE.md`, `GLOSSARY.md`, `FAQ.md`, `RELEASE_NOTES.md`, `MIGRATION.md`, `DEPRECATION_POLICY.md`, `UPGRADING.md`, `DECISION_LOG.md`, `COMMUNICATION_CHANNELS.md`, `MEETING_NOTES.md`, `LOCAL_DEVELOPMENT.md`, `DEBUGGING_GUIDE.md`, `CLI_REFERENCE.md`, `BUILD_SYSTEM.md`, `CODING_STANDARDS.md`, `DOC_CONVENTIONS.md`, `RFC_PROCESS.md`, `TECH_DEBT.md`, `AGENTS.md`, `AUDIT_REPORT.md`.
- **Architecture & Data:** `SYSTEM_DESIGN.md`, `DOMAIN_MODEL.md`, `DATA_DICTIONARY.md`, `SCHEMA_EVOLUTION.md`, `API_SPEC.md`, `PROTOCOL_SPEC.md`, `STATE_MACHINE.md`, `EVENT_CATALOG.md`, `EVENT_SCHEMA_REGISTRY.md`, `ANALYTICS_TAXONOMY.md`, `DATA_PIPELINE.md`, `CONCURRENCY_MODEL.md`, `MEMORY_MANAGEMENT.md`, `CACHING_STRATEGY.md`, `NETWORK_TOPOLOGY.md`, `STORAGE_ENGINE.md`, `DEPENDENCY_POLICY.md`, `PERFORMANCE_BENCHMARKS.md`, `SCALABILITY_MATRIX.md`, `FEATURE_FLAGS.md`, `PLUGIN_ARCHITECTURE.md`, `MODDING_API.md`, `AI_BEHAVIOR_TREES.md`, `docs/adr/0001-record-architecture-decisions.md`, `docs/adr/TEMPLATE.md`, `docs/rfcs/TEMPLATE.md`.
- **SRE, DevOps & QA:** `runbooks.md`, `playbooks.md`, `disaster_recovery.md`, `business_continuity.md`, `slo_sla_sli.md`, `error_budgets.md`, `alerting_matrix.md`, `on_call_rotation.md`, `postmortem_template.md`, `blameless_retrospective.md`, `root_cause_analysis.md`, `rollback_procedures.md`, `zero_downtime_migrations.md`, `canary_deployments.md`, `chaos_engineering.md`, `capacity_planning.md`, `load_testing.md`, `stress_testing.md`, `soak_testing.md`, `observability_pipeline.md`, `telemetry_spec.md`, `log_aggregation.md`, `tracing.md`, `secrets_management.md`, `key_rotation.md`, `immutable_infrastructure.md`, `cost_optimization.md`, `backups.md`, `deployment validation.md`, `discipline.md`, `environment hardening.md`, `incident response.md`, `monitoring.md`, `real-world QA.md`, `test_strategy.md`, `test_harness.md`, `edge_cases.md`, `invariants.md`, `regression_suite.md`, `smoke_tests.md`, `fuzz_testing.md`, `uat_checklist.md`, `bug_triage_protocol.md`, `severity_definitions.md`, `compatibility_matrix.md`, `accessibility_qa.md`, `localization_qa.md`, `determinism_validation.md`.
- **Security, Privacy & Legal:** `SECURITY.md`, `security_spec.md`, `THREAT_MODEL.md`, `ATTACK_SURFACE.md`, `TRUST_BOUNDARIES.md`, `ZERO_TRUST_POLICY.md`, `VULNERABILITY_DISCLOSURE.md`, `BUG_BOUNTY.md`, `PENETRATION_TESTING.md`, `CRYPTOGRAPHY_SPEC.md`, `ACCESS_CONTROL.md`, `RBAC_MATRIX.md`, `AUTH_FLOWS.md`, `AUDIT_LOGGING.md`, `SUPPLY_CHAIN_SECURITY.md`, `SBOM.md`, `SANDBOXING.md`, `DATA_CLASSIFICATION.md`, `DATA_RETENTION.md`, `INCIDENT_FORENSICS.md`, `LEGAL.md`, `EULA.md`, `PRIVACY.md`, `TERMS.md`, `LICENSE.md`, `CODE_OF_CONDUCT.md`, `COMMUNITY_GUIDELINES.md`, `ACCEPTABLE_USE_POLICY.md`, `COOKIE_POLICY.md`, `DATA_PROCESSING_AGREEMENT.md`, `GDPR_COMPLIANCE.md`, `CCPA_COMPLIANCE.md`, `EXPORT_COMPLIANCE.md`, `PATENTS.md`, `TRADEMARKS.md`, `COPYRIGHT.md`, `DMCA_POLICY.md`, `THIRD_PARTY_NOTICES.md`, `OPEN_SOURCE_LICENSES.md`, `SUBPROCESSORS.md`, `WAIVER.md`, `ETHICS.md`, `AI_USAGE_POLICY.md`, `CONTENT_MODERATION_POLICY.md`.

---

## 3. 525 Speed-Test Domain Markdown Specifications, Templates & Workflows

### Folder 01: Measurement Physics & Throughput Algorithms (`docs/01-measurement-physics/` — 50 files)
1. `docs/01-measurement-physics/THROUGHPUT_MATHEMATICS.md`
2. `docs/01-measurement-physics/GOODPUT_VS_RAW_THROUGHPUT.md`
3. `docs/01-measurement-physics/TCP_OVERHEAD_COMPENSATION.md`
4. `docs/01-measurement-physics/TLS_RECORD_FRAMING_OVERHEAD.md`
5. `docs/01-measurement-physics/IP_HEADER_ACCOUNTING_V4_V6.md`
6. `docs/01-measurement-physics/ETHERNET_MTU_AND_MSS_CALIBRATION.md`
7. `docs/01-measurement-physics/TCP_SLOW_START_EXCLUSION_WINDOW.md`
8. `docs/01-measurement-physics/STEADY_STATE_SATURATION_DETECTION.md`
9. `docs/01-measurement-physics/MOVING_WINDOW_INTEGRATION.md`
10. `docs/01-measurement-physics/TRIMMED_MEAN_PERCENTILE_TRIMMING.md`
11. `docs/01-measurement-physics/EWMA_SMOOTHING_FOR_GAUGE_UI.md`
12. `docs/01-measurement-physics/MULTI_STREAM_AGGREGATION_MODEL.md`
13. `docs/01-measurement-physics/ADAPTIVE_STREAM_SCALING.md`
14. `docs/01-measurement-physics/SINGLE_VS_MULTI_CONNECTION_RATIO.md`
15. `docs/01-measurement-physics/BANDWIDTH_DELAY_PRODUCT_BDP.md`
16. `docs/01-measurement-physics/TCP_RECEIVE_WINDOW_RWIN_TUNING.md`
17. `docs/01-measurement-physics/TCP_CONGESTION_CONTROL_BBR_CUBIC.md`
18. `docs/01-measurement-physics/UPLOAD_BUFFER_BLOAT_DISTORTION.md`
19. `docs/01-measurement-physics/SOCKET_SEND_BUFFER_SO_SNDBUF.md`
20. `docs/01-measurement-physics/SOCKET_RECV_BUFFER_SO_RCVBUF.md`
21. `docs/01-measurement-physics/ZERO_COPY_PAYLOAD_GENERATION.md`
22. `docs/01-measurement-physics/INCOMPRESSIBLE_ENTROPY_PAYLOADS.md`
23. `docs/01-measurement-physics/ANTI_COMPRESSION_ISP_MITIGATION.md`
24. `docs/01-measurement-physics/ANTI_CACHING_NONCE_STRATEGY.md`
25. `docs/01-measurement-physics/MICROSECOND_MONOTONIC_CLOCKING.md`
26. `docs/01-measurement-physics/SYSTEM_NANOTIME_DRIFT_GUARD.md`
27. `docs/01-measurement-physics/KERNEL_SO_TIMESTAMPING.md`
28. `docs/01-measurement-physics/NIC_BYTE_COUNTER_CROSS_CHECK.md`
29. `docs/01-measurement-physics/TRAFFIC_STATS_UID_VALIDATION.md`
30. `docs/01-measurement-physics/BACKGROUND_TRAFFIC_NOISE_FLOOR.md`
31. `docs/01-measurement-physics/SUB_SECOND_WARMUP_HEURISTICS.md`
32. `docs/01-measurement-physics/DYNAMIC_TEST_DURATION_SCALING.md`
33. `docs/01-measurement-physics/DATA_CAP_SAVER_MODE_MATH.md`
34. `docs/01-measurement-physics/GIGABIT_PLUS_10GBPS_SCALING.md`
35. `docs/01-measurement-physics/ULTRA_LOW_SPEED_2G_EDGE_HANDLING.md`
36. `docs/01-measurement-physics/SATELLITE_HIGH_BDP_STARLINK_TUNING.md`
37. `docs/01-measurement-physics/ASYMMETRIC_LINK_DETECTION_DOCSIS.md`
38. `docs/01-measurement-physics/GPON_FIBER_BURST_SHAPING.md`
39. `docs/01-measurement-physics/ISP_POWERBOOST_BURST_FILTERING.md`
40. `docs/01-measurement-physics/TRANSPARENT_PROXY_DETECTION.md`
41. `docs/01-measurement-physics/TCP_ACCELERATOR_WAN_OPT_DETECTION.md`
42. `docs/01-measurement-physics/PACKET_REORDERING_IMPACT_MODEL.md`
43. `docs/01-measurement-physics/DUP_ACK_AND_RETRANSMIT_PENALTY.md`
44. `docs/01-measurement-physics/ECN_CE_MARKING_TELEMETRY.md`
45. `docs/01-measurement-physics/UNIT_CONVERSION_MBPS_MIBPS_GBPS.md`
46. `docs/01-measurement-physics/ROUNDING_PRECISION_AND_SIG_FIGS.md`
47. `docs/01-measurement-physics/CONFIDENCE_INTERVAL_ESTIMATION.md`
48. `docs/01-measurement-physics/MEASUREMENT_UNCERTAINTY_BUDGET.md`
49. `docs/01-measurement-physics/REFERENCE_LAB_CALIBRATION_SPEC.md`
50. `docs/01-measurement-physics/ITU_T_Y1540_COMPLIANCE.md`

### Folder 02: Latency, Jitter & Bufferbloat Engine (`docs/02-latency-jitter-bufferbloat/` — 45 files)
51. `docs/02-latency-jitter-bufferbloat/IDLE_RTT_PING_METHODOLOGY.md`
52. `docs/02-latency-jitter-bufferbloat/LOADED_DOWNLOAD_RTT_MEASUREMENT.md`
53. `docs/02-latency-jitter-bufferbloat/LOADED_UPLOAD_RTT_MEASUREMENT.md`
54. `docs/02-latency-jitter-bufferbloat/BUFFERBLOAT_GRADING_ALGORITHM.md`
55. `docs/02-latency-jitter-bufferbloat/RESPONSIVENESS_RPM_APPLE_SPEC.md`
56. `docs/02-latency-jitter-bufferbloat/RFC_3550_RTP_JITTER_FORMULA.md`
57. `docs/02-latency-jitter-bufferbloat/IPDV_INTER_PACKET_DELAY_VARIATION.md`
58. `docs/02-latency-jitter-bufferbloat/MAPDV_MEAN_ABSOLUTE_JITTER.md`
59. `docs/02-latency-jitter-bufferbloat/TAIL_LATENCY_P95_P99_P999.md`
60. `docs/02-latency-jitter-bufferbloat/TCP_HANDSHAKE_SYN_RTT.md`
61. `docs/02-latency-jitter-bufferbloat/TLS_13_HANDSHAKE_LATENCY.md`
62. `docs/02-latency-jitter-bufferbloat/HTTP_TTFB_TIME_TO_FIRST_BYTE.md`
63. `docs/02-latency-jitter-bufferbloat/UDP_ECHO_PROBE_PROTOCOL.md`
64. `docs/02-latency-jitter-bufferbloat/ICMP_RAW_VS_UNPRIVILEGED_DGRAM.md`
65. `docs/02-latency-jitter-bufferbloat/QUIC_PING_FRAME_LATENCY.md`
66. `docs/02-latency-jitter-bufferbloat/WEBSOCKET_PONG_RTT_FALLBACK.md`
67. `docs/02-latency-jitter-bufferbloat/PACKET_LOSS_BURST_GILBERT_ELLIOTT.md`
68. `docs/02-latency-jitter-bufferbloat/MICRO_OUTAGE_DETECTION_10MS.md`
69. `docs/02-latency-jitter-bufferbloat/OUT_OF_ORDER_PACKET_TRACKING.md`
70. `docs/02-latency-jitter-bufferbloat/DUPLICATE_PACKET_DETECTION.md`
71. `docs/02-latency-jitter-bufferbloat/ONE_WAY_DELAY_SKEW_ANALYSIS.md`
72. `docs/02-latency-jitter-bufferbloat/NTP_PTP_CLOCK_SYNCHRONIZATION.md`
73. `docs/02-latency-jitter-bufferbloat/AQM_FQ_CODEL_CAKE_FINGERPRINTING.md`
74. `docs/02-latency-jitter-bufferbloat/FIFO_TAIL_DROP_QUEUE_DETECTION.md`
75. `docs/02-latency-jitter-bufferbloat/DOCSIS_PIE_AQM_BEHAVIOR.md`
76. `docs/02-latency-jitter-bufferbloat/CELLULAR_RLC_HARQ_RETX_SPIKES.md`
77. `docs/02-latency-jitter-bufferbloat/WIFI_CSMA_CA_CONTENTION_JITTER.md`
78. `docs/02-latency-jitter-bufferbloat/WIFI_POWER_SAVE_PS_POLL_LATENCY.md`
79. `docs/02-latency-jitter-bufferbloat/GAMING_MOS_LATENCY_SCORE.md`
80. `docs/02-latency-jitter-bufferbloat/VOIP_E_MODEL_R_FACTOR_MOS.md`
81. `docs/02-latency-jitter-bufferbloat/VIDEO_CONFERENCING_WEBRTC_READINESS.md`
82. `docs/02-latency-jitter-bufferbloat/CLOUD_GAMING_GEFORCE_XCLOUD_SCORE.md`
83. `docs/02-latency-jitter-bufferbloat/FIRST_HOP_GATEWAY_PING.md`
84. `docs/02-latency-jitter-bufferbloat/ISP_BRAS_BNG_HOP_ISOLATION.md`
85. `docs/02-latency-jitter-bufferbloat/TRANSIT_PEERING_HOP_BREAKDOWN.md`
86. `docs/02-latency-jitter-bufferbloat/PARIS_DUBLIN_TRACEROUTE_ENGINE.md`
87. `docs/02-latency-jitter-bufferbloat/MTR_CONTINUOUS_PATH_PROBING.md`
88. `docs/02-latency-jitter-bufferbloat/ECMP_LOAD_BALANCER_PATH_PINNING.md`
89. `docs/02-latency-jitter-bufferbloat/ICMP_RATE_LIMITING_FILTER.md`
90. `docs/02-latency-jitter-bufferbloat/MPLS_TUNNEL_TTL_PROPAGATION.md`
91. `docs/02-latency-jitter-bufferbloat/IPV6_EXTENSION_HEADER_DROP_TEST.md`
92. `docs/02-latency-jitter-bufferbloat/DNS_RESOLVER_LATENCY_BENCHMARK.md`
93. `docs/02-latency-jitter-bufferbloat/DOH_DOT_DOQ_LATENCY_COMPARISON.md`
94. `docs/02-latency-jitter-bufferbloat/LATENCY_HISTOGRAM_BINNING_SPEC.md`
95. `docs/02-latency-jitter-bufferbloat/JITTER_CDF_VISUALIZATION_SPEC.md`

### Folder 03: Network Protocols & Transport Layer (`docs/03-network-protocols/` — 45 files)
96. `docs/03-network-protocols/HTTP11_PIPELINING_AND_KEEPALIVE.md`
97. `docs/03-network-protocols/HTTP2_MULTIPLEXING_STREAM_WEIGHTS.md`
98. `docs/03-network-protocols/HTTP2_FLOW_CONTROL_WINDOW_STALLS.md`
99. `docs/03-network-protocols/HTTP3_QUIC_TRANSPORT_ENGINE.md`
100. `docs/03-network-protocols/QUIC_0RTT_CONNECTION_RESUMPTION.md`
101. `docs/03-network-protocols/QUIC_CONNECTION_MIGRATION_WIFI_5G.md`
102. `docs/03-network-protocols/RAW_TCP_BINARY_STREAM_PROTOCOL.md`
103. `docs/03-network-protocols/WEBSOCKET_BINARY_FRAME_ENGINE.md`
104. `docs/03-network-protocols/WEBRTC_SCTP_DATA_CHANNEL_TEST.md`
105. `docs/03-network-protocols/IPERF3_COMPATIBILITY_MODE.md`
106. `docs/03-network-protocols/NDT7_MLAB_PROTOCOL_ADAPTER.md`
107. `docs/03-network-protocols/OOKLA_STYLE_HTTP_LEGACY_FALLBACK.md`
108. `docs/03-network-protocols/CLOUDFLARE_EDGE_SPEED_ENDPOINT_SPEC.md`
109. `docs/03-network-protocols/DUAL_STACK_IPV4_IPV6_RACING.md`
110. `docs/03-network-protocols/HAPPY_EYEBALLS_RFC_8305_IMPL.md`
111. `docs/03-network-protocols/IPV6_ONLY_NAT64_DNS64_SUPPORT.md`
112. `docs/03-network-protocols/CLAT_464XLAT_OVERHEAD_DETECTION.md`
113. `docs/03-network-protocols/DS_LITE_CGNAT_DETECTION.md`
114. `docs/03-network-protocols/TEREDO_6TO4_TUNNEL_DETECTION.md`
115. `docs/03-network-protocols/MTU_PATH_DISCOVERY_PMTUD_BLACKHOLE.md`
116. `docs/03-network-protocols/TCP_MSS_CLAMPING_DIAGNOSTICS.md`
117. `docs/03-network-protocols/TLS_13_CIPHER_SUITE_ACCELERATION.md`
118. `docs/03-network-protocols/CHACHA20_POLY1305_VS_AES_GCM_CPU.md`
119. `docs/03-network-protocols/BORINGSSL_CONSCRYPT_NATIVE_TUNING.md`
120. `docs/03-network-protocols/CERTIFICATE_PINNING_AND_SPKI_HASH.md`
121. `docs/03-network-protocols/OCSP_STAPLING_HANDSHAKE_OPT.md`
122. `docs/03-network-protocols/OKHTTP_CONNECTION_POOL_TUNING.md`
123. `docs/03-network-protocols/OKHTTP_EVENT_LISTENER_TELEMETRY.md`
124. `docs/03-network-protocols/CRONET_QUIC_ENGINE_INTEGRATION.md`
125. `docs/03-network-protocols/NETTY_NIO_EPOLL_SERVER_STACK.md`
126. `docs/03-network-protocols/LINUX_IO_URING_DAEMON_SPEC.md`
127. `docs/03-network-protocols/TCP_NODELAY_NAGLE_DISABLE.md`
128. `docs/03-network-protocols/TCP_QUICKACK_SOCKET_OPTION.md`
129. `docs/03-network-protocols/SO_KEEPALIVE_AND_USER_TIMEOUT.md`
130. `docs/03-network-protocols/TCP_INFO_STRUCT_EXTRACTION.md`
131. `docs/03-network-protocols/VPN_TUNNEL_DETECTION_AND_BYPASS.md`
132. `docs/03-network-protocols/WIREGUARD_OPENVPN_OVERHEAD_CALC.md`
133. `docs/03-network-protocols/WARP_ICLOUD_RELAY_DETECTION.md`
134. `docs/03-network-protocols/HTTP_PROXY_PAC_AUTODISCOVERY.md`
135. `docs/03-network-protocols/CAPTIVE_PORTAL_WALLED_GARDEN_CHECK.md`
136. `docs/03-network-protocols/FIREWALL_PORT_80_443_8080_FALLBACK.md`
137. `docs/03-network-protocols/UDP_BLOCKED_FALLBACK_STATE_MACHINE.md`
138. `docs/03-network-protocols/DNSSEC_VALIDATION_CHECK.md`
139. `docs/03-network-protocols/DNS_HIJACKING_NXDOMAIN_PROBE.md`
140. `docs/03-network-protocols/BGP_ANYCAST_ROUTE_FLAP_RECOVERY.md`

### Folder 04: Server Infrastructure, Anycast & Routing (`docs/04-server-infrastructure/` — 45 files)
141. `docs/04-server-infrastructure/SERVER_SELECTION_ALGORITHM.md`
142. `docs/04-server-infrastructure/MULTI_SERVER_PARALLEL_PROBING.md`
143. `docs/04-server-infrastructure/ANYCAST_VS_UNICAST_TEST_NODES.md`
144. `docs/04-server-infrastructure/BGP_ASN_AFFINITY_MATCHING.md`
145. `docs/04-server-infrastructure/ON_NET_ISP_HOSTED_NODE_PREFERENCE.md`
146. `docs/04-server-infrastructure/IXP_INTERNET_EXCHANGE_PROXIMITY.md`
147. `docs/04-server-infrastructure/HAVERSINE_GEO_DISTANCE_FALLBACK.md`
148. `docs/04-server-infrastructure/EDNS_CLIENT_SUBNET_ECS_ROUTING.md`
149. `docs/04-server-infrastructure/SERVER_LOAD_BALANCING_SHEDDING.md`
150. `docs/04-server-infrastructure/NODE_CAPACITY_RESERVATION_TOKENS.md`
151. `docs/04-server-infrastructure/SIGNED_EPHEMERAL_TEST_TOKENS.md`
152. `docs/04-server-infrastructure/ANTI_DDOS_RATE_LIMITING_NODES.md`
153. `docs/04-server-infrastructure/SERVER_NIC_10G_25G_100G_SPECS.md`
154. `docs/04-server-infrastructure/LINUX_SYSCTL_NETWORK_TUNING.md`
155. `docs/04-server-infrastructure/RPS_RFS_XPS_IRQ_AFFINITY.md`
156. `docs/04-server-infrastructure/XDP_EBPF_PACKET_ACCELERATION.md`
157. `docs/04-server-infrastructure/TLS_TERMINATION_KTLS_OFFLOAD.md`
158. `docs/04-server-infrastructure/SERVER_HEALTH_HEARTBEAT_PROTOCOL.md`
159. `docs/04-server-infrastructure/NODE_DEGRADATION_CIRCUIT_BREAKER.md`
160. `docs/04-server-infrastructure/SERVER_DIRECTORY_JSON_SCHEMA.md`
161. `docs/04-server-infrastructure/SERVER_LIST_DELTA_SYNC.md`
162. `docs/04-server-infrastructure/SPONSORED_NODE_ONBOARDING_GUIDE.md`
163. `docs/04-server-infrastructure/NODE_COMPLIANCE_AUDIT_BOT.md`
164. `docs/04-server-infrastructure/REGIONAL_POP_TOPOLOGY_INDIA_APAC.md`
165. `docs/04-server-infrastructure/REGIONAL_POP_TOPOLOGY_NA_EU.md`
166. `docs/04-server-infrastructure/SUBSEA_CABLE_LATENCY_BASELINE.md`
167. `docs/04-server-infrastructure/MULTI_CDN_FAILOVER_STRATEGY.md`
168. `docs/04-server-infrastructure/SERVER_CLOCK_DRIFT_MONITORING.md`
169. `docs/04-server-infrastructure/CONTROL_PLANE_API_GATEWAY.md`
170. `docs/04-server-infrastructure/TELEMETRY_INGESTION_KAFKA_SPEC.md`
171. `docs/04-server-infrastructure/CLICKHOUSE_TIMESERIES_SCHEMA.md`
172. `docs/04-server-infrastructure/GEOIP_MAXMIND_ASN_ENRICHMENT.md`
173. `docs/04-server-infrastructure/REVERSE_DNS_PTR_CLASSIFICATION.md`
174. `docs/04-server-infrastructure/SERVER_TLS_CERT_AUTO_RENEWAL.md`
175. `docs/04-server-infrastructure/CONTAINERIZED_NODE_DOCKER_COMPOSE.md`
176. `docs/04-server-infrastructure/BARE_METAL_PROVISIONING_ANSIBLE.md`
177. `docs/04-server-infrastructure/NODE_BANDWIDTH_BILLING_QUOTAS.md`
178. `docs/04-server-infrastructure/SYNTHETIC_CANARY_CLIENT_NODES.md`
179. `docs/04-server-infrastructure/SERVER_BLACKLIST_QUARANTINE.md`
180. `docs/04-server-infrastructure/IPV6_BGP_ANNOUNCEMENT_POLICY.md`
181. `docs/04-server-infrastructure/RPKI_ROA_ROUTE_ORIGIN_VALIDATION.md`
182. `docs/04-server-infrastructure/MANRS_ROUTING_SECURITY_COMPLIANCE.md`
183. `docs/04-server-infrastructure/EDGE_WORKER_LIGHTWEIGHT_PROBE.md`
184. `docs/04-server-infrastructure/CUSTOM_PRIVATE_SERVER_MODE.md`
185. `docs/04-server-infrastructure/ENTERPRISE_LAN_APPLIANCE_IMAGE.md`

### Folder 05: Android Client Architecture & Jetpack Compose (`docs/05-android-client-architecture/` — 45 files)
186. `docs/05-android-client-architecture/CLEAN_ARCHITECTURE_LAYER_MAP.md`
187. `docs/05-android-client-architecture/UNIDIRECTIONAL_DATA_FLOW_MVI.md`
188. `docs/05-android-client-architecture/SPEED_TEST_ENGINE_STATE_MACHINE.md`
189. `docs/05-android-client-architecture/COROUTINE_DISPATCHER_ISOLATION.md`
190. `docs/05-android-client-architecture/STRUCTURED_CONCURRENCY_CANCELLATION.md`
191. `docs/05-android-client-architecture/MANUAL_DI_APP_CONTAINER.md`
192. `docs/05-android-client-architecture/LAZY_INITIALIZATION_GRAPH.md`
193. `docs/05-android-client-architecture/JETPACK_COMPOSE_RECOMPOSITION_BUDGET.md`
194. `docs/05-android-client-architecture/CANVAS_SPEEDOMETER_60FPS_120FPS.md`
195. `docs/05-android-client-architecture/REALTIME_THROUGHPUT_SPARKLINE_SPEC.md`
196. `docs/05-android-client-architecture/HAPTIC_FEEDBACK_CURVE_MAPPING.md`
197. `docs/05-android-client-architecture/TYPE_SAFE_NAVIGATION_SERIALIZATION.md`
198. `docs/05-android-client-architecture/DEEP_LINKING_AND_APP_LINKS.md`
199. `docs/05-android-client-architecture/FOREGROUND_SERVICE_NETWORK_MONITOR.md`
200. `docs/05-android-client-architecture/WORKMANAGER_PERIODIC_HEALTH_CHECKS.md`
201. `docs/05-android-client-architecture/DOZE_MODE_AND_APP_STANDBY_BUCKETS.md`
202. `docs/05-android-client-architecture/CONNECTIVITY_MANAGER_NETWORK_CALLBACK.md`
203. `docs/05-android-client-architecture/NETWORK_CAPABILITIES_INSPECTION.md`
204. `docs/05-android-client-architecture/LINK_PROPERTIES_DNS_ROUTE_PARSER.md`
205. `docs/05-android-client-architecture/WIFI_MANAGER_RSSI_LINK_SPEED.md`
206. `docs/05-android-client-architecture/WIFI_6_6E_7_MLO_DETECTION.md`
207. `docs/05-android-client-architecture/TELEPHONY_MANAGER_5G_NR_SA_NSA.md`
208. `docs/05-android-client-architecture/SIGNAL_STRENGTH_RSRP_RSRQ_SINR.md`
209. `docs/05-android-client-architecture/CELL_IDENTITY_EARFCN_NRARFCN.md`
210. `docs/05-android-client-architecture/DUAL_SIM_ACTIVE_DATA_SUBSCRIPTION.md`
211. `docs/05-android-client-architecture/WAKE_LOCK_AND_WIFI_HIGH_PERF_LOCK.md`
212. `docs/05-android-client-architecture/THERMAL_THROTTLING_POWER_MANAGER.md`
213. `docs/05-android-client-architecture/BATTERY_DRAIN_PER_TEST_BUDGET.md`
214. `docs/05-android-client-architecture/ROOM_DATABASE_SCHEMA_V7.md`
215. `docs/05-android-client-architecture/PROTO_DATASTORE_PREFERENCES.md`
216. `docs/05-android-client-architecture/ANDROID_KEYSTORE_INTEGRITY_SIGNING.md`
217. `docs/05-android-client-architecture/PLAY_INTEGRITY_API_ATTESTATION.md`
218. `docs/05-android-client-architecture/GOOGLE_PLAY_BILLING_PRO_TIER.md`
219. `docs/05-android-client-architecture/APPEND_ONLY_BILLING_AUDIT_LEDGER.md`
220. `docs/05-android-client-architecture/HASH_CHAINED_INTEGRATION_LEDGER.md`
221. `docs/05-android-client-architecture/PDF_EVIDENCE_EXPORTER_SPEC.md`
222. `docs/05-android-client-architecture/CSV_JSON_TELEMETRY_EXPORT.md`
223. `docs/05-android-client-architecture/SHARE_CARD_IMAGE_RENDERER.md`
224. `docs/05-android-client-architecture/GLANCE_HOME_SCREEN_WIDGET.md`
225. `docs/05-android-client-architecture/QUICK_SETTINGS_TILE_INTEGRATION.md`
226. `docs/05-android-client-architecture/ANDROID_AUTO_AND_WEAR_OS_COMPANION.md`
227. `docs/05-android-client-architecture/EDGE_TO_EDGE_INSETS_ANDROID_15_16.md`
228. `docs/05-android-client-architecture/PREDICTIVE_BACK_GESTURE_SUPPORT.md`
229. `docs/05-android-client-architecture/BASELINE_PROFILES_STARTUP_OPT.md`
230. `docs/05-android-client-architecture/STARTUP_PROFILER_TTID_TTFD.md`

### Folder 06: Android RAM, ROM & Play Vitals Optimization (`docs/06-ram-rom-vitals/` — 45 files)
231. `docs/06-ram-rom-vitals/GOOGLE_PLAY_FEB_2027_MEMORY_POLICY.md`
232. `docs/06-ram-rom-vitals/DYNAMIC_RAM_ANONYMOUS_RSS_SWAP.md`
233. `docs/06-ram-rom-vitals/4GB_6GB_8GB_RAM_TIER_BUDGETS.md`
234. `docs/06-ram-rom-vitals/FOREGROUND_90MB_STEADY_STATE_SPEC.md`
235. `docs/06-ram-rom-vitals/BACKGROUND_45MB_TRIM_TARGET.md`
236. `docs/06-ram-rom-vitals/COMPONENT_CALLBACKS2_TRIM_LEVELS.md`
237. `docs/06-ram-rom-vitals/OKHTTP_CONNECTION_POOL_EVICTION.md`
238. `docs/06-ram-rom-vitals/ZERO_RETAINED_BG_BITMAP_POLICY.md`
239. `docs/06-ram-rom-vitals/BITMAP_DOWNSCALER_RGB565_STRATEGY.md`
240. `docs/06-ram-rom-vitals/DETERMINISTIC_BITMAP_RECYCLE_FINALLY.md`
241. `docs/06-ram-rom-vitals/VECTOR_CANVAS_OVER_RASTER_POLICY.md`
242. `docs/06-ram-rom-vitals/FIXED_BUFFER_POOLING_64KB.md`
243. `docs/06-ram-rom-vitals/GC_PRESSURE_AND_ALLOCATION_RATE.md`
244. `docs/06-ram-rom-vitals/NATIVE_HEAP_JEMALLOC_SCUDO_AUDIT.md`
245. `docs/06-ram-rom-vitals/DEX_25_PERCENT_SHRINK_COMPLIANCE.md`
246. `docs/06-ram-rom-vitals/R8_FULL_MODE_CONFIGURATION.md`
247. `docs/06-ram-rom-vitals/PROGUARD_KEEP_RULES_AUDIT.md`
248. `docs/06-ram-rom-vitals/RELEASE_LOG_STRIPPING_ASSUMENOSIDEEFFECTS.md`
249. `docs/06-ram-rom-vitals/KOTLIN_REFLECT_MOSHI_ELIMINATION.md`
250. `docs/06-ram-rom-vitals/RESOURCE_SHRINKING_STRICT_MODE.md`
251. `docs/06-ram-rom-vitals/LOCALE_CONFIG_EN_ROM_PRUNING.md`
252. `docs/06-ram-rom-vitals/16KB_NATIVE_PAGE_ALIGNMENT.md`
253. `docs/06-ram-rom-vitals/UNCOMPRESSED_JNI_ZERO_COPY_MMAP.md`
254. `docs/06-ram-rom-vitals/ROOM_WAL_CHECKPOINT_TRUNCATE.md`
255. `docs/06-ram-rom-vitals/SQLITE_PRAGMA_OPTIMIZE_SCHEDULE.md`
256. `docs/06-ram-rom-vitals/HEALTH_LOG_500_ROW_RETENTION.md`
257. `docs/06-ram-rom-vitals/SHARE_CACHE_8MB_15_FILE_LRU.md`
258. `docs/06-ram-rom-vitals/PDF_TEMP_FILE_CLEANUP_POLICY.md`
259. `docs/06-ram-rom-vitals/PLAY_MEMORY_POLICY_EVALUATOR_SPEC.md`
260. `docs/06-ram-rom-vitals/LIVE_VITALS_DIAGNOSTICS_CARD.md`
261. `docs/06-ram-rom-vitals/DEBUG_MEMORY_INFO_PSS_SAMPLING.md`
262. `docs/06-ram-rom-vitals/ACTIVITY_MANAGER_LOW_MEM_GUARD.md`
263. `docs/06-ram-rom-vitals/PERFETTO_HEAP_PROFILE_WORKFLOW.md`
264. `docs/06-ram-rom-vitals/DUMPSYS_MEMINFO_CI_PARSER.md`
265. `docs/06-ram-rom-vitals/APK_ANALYZER_DEX_DIFF_GATE.md`
266. `docs/06-ram-rom-vitals/AAB_BUNDLETOOL_SIZE_VERIFICATION.md`
267. `docs/06-ram-rom-vitals/COROUTINE_LEAK_STATIC_LINT_RULES.md`
268. `docs/06-ram-rom-vitals/CONTEXT_LEAK_PREVENTION_CHECKLIST.md`
269. `docs/06-ram-rom-vitals/VIEWMODEL_ONCLEARED_RESOURCE_AUDIT.md`
270. `docs/06-ram-rom-vitals/OKHTTP_INTERCEPTOR_ZERO_BUFFERING.md`
271. `docs/06-ram-rom-vitals/ZRAM_COMPRESSION_RATIO_ANALYSIS.md`
272. `docs/06-ram-rom-vitals/LMKD_LOW_MEMORY_KILLER_SURVIVAL.md`
273. `docs/06-ram-rom-vitals/ANR_PREVENTION_MAIN_THREAD_IO.md`
274. `docs/06-ram-rom-vitals/STRICT_MODE_VM_THREAD_POLICIES.md`
275. `docs/06-ram-rom-vitals/PLAY_CONSOLE_VITALS_ALERT_PLAYBOOK.md`

### Folder 07: Radio, Wi-Fi, Cellular & ISP Diagnostics (`docs/07-radio-isp-diagnostics/` — 45 files)
276. `docs/07-radio-isp-diagnostics/ISP_THROTTLING_DETECTION_ENGINE.md`
277. `docs/07-radio-isp-diagnostics/VIDEO_STREAMING_SHAPING_PROBE.md`
278. `docs/07-radio-isp-diagnostics/WEHE_DIFFERENTIAL_TRAFFIC_TEST.md`
279. `docs/07-radio-isp-diagnostics/PORT_THROTTLING_COMPARISON.md`
280. `docs/07-radio-isp-diagnostics/PEAK_HOUR_CONGESTION_INDEX.md`
281. `docs/07-radio-isp-diagnostics/ISP_SLA_COMPLIANCE_REPORT_SPEC.md`
282. `docs/07-radio-isp-diagnostics/FCC_BROADBAND_LABEL_VERIFIER.md`
283. `docs/07-radio-isp-diagnostics/TRAI_MYSPEED_BENCHMARK_ALIGNMENT.md`
284. `docs/07-radio-isp-diagnostics/BEREC_NET_NEUTRALITY_TEST_SPEC.md`
285. `docs/07-radio-isp-diagnostics/WIFI_CHANNEL_INTERFERENCE_ANALYZER.md`
286. `docs/07-radio-isp-diagnostics/24GHZ_VS_5GHZ_VS_6GHZ_BAND_ADVICE.md`
287. `docs/07-radio-isp-diagnostics/WIFI_CHANNEL_WIDTH_20_40_80_160_320.md`
288. `docs/07-radio-isp-diagnostics/WIFI_MCS_INDEX_PHY_RATE_TABLE.md`
289. `docs/07-radio-isp-diagnostics/WIFI_ROAMING_80211K_V_R_HANDOFF.md`
290. `docs/07-radio-isp-diagnostics/MESH_BACKHAUL_BOTTLENECK_DETECTOR.md`
291. `docs/07-radio-isp-diagnostics/ROUTER_WAN_VS_LAN_ISOLATION.md`
292. `docs/07-radio-isp-diagnostics/DOUBLE_NAT_DETECTION_TRACEROUTE.md`
293. `docs/07-radio-isp-diagnostics/UPNP_NAT_PMP_PORT_MAPPING_CHECK.md`
294. `docs/07-radio-isp-diagnostics/IPV6_PREFIX_DELEGATION_AUDIT.md`
295. `docs/07-radio-isp-diagnostics/5G_NR_C_BAND_N78_MMWAVE_N258.md`
296. `docs/07-radio-isp-diagnostics/5G_DSS_DYNAMIC_SPECTRUM_SHARING.md`
297. `docs/07-radio-isp-diagnostics/LTE_CARRIER_AGGREGATION_CA_DETECTION.md`
298. `docs/07-radio-isp-diagnostics/CELL_TOWER_PCI_TAC_ECI_LOGGING.md`
299. `docs/07-radio-isp-diagnostics/SIGNAL_COVERAGE_HEATMAP_WALK_TEST.md`
300. `docs/07-radio-isp-diagnostics/INDOOR_DEADZONE_SONAR_BEEP_MODE.md`
301. `docs/07-radio-isp-diagnostics/FIBER_ONT_OPTICAL_POWER_NOTES.md`
302. `docs/07-radio-isp-diagnostics/DOCSIS_31_OFDM_CHANNEL_SYMPTOMS.md`
303. `docs/07-radio-isp-diagnostics/DSL_VDSL2_VECTORING_ATTENUATION.md`
304. `docs/07-radio-isp-diagnostics/STARLINK_LEO_HANDOVER_15S_CYCLE.md`
305. `docs/07-radio-isp-diagnostics/GEO_SATELLITE_600MS_RTT_PROFILE.md`
306. `docs/07-radio-isp-diagnostics/PUBLIC_WIFI_CAPTIVE_THROTTLE_TEST.md`
307. `docs/07-radio-isp-diagnostics/AIRPORT_HOTEL_PORT_BLOCK_MATRIX.md`
308. `docs/07-radio-isp-diagnostics/CORPORATE_SSL_INSPECTION_MITM_WARN.md`
309. `docs/07-radio-isp-diagnostics/DNS_LEAK_AND_RESOLVER_AUDIT.md`
310. `docs/07-radio-isp-diagnostics/BGP_HIJACK_ROUTE_ANOMALY_ALERT.md`
311. `docs/07-radio-isp-diagnostics/ASN_PEERING_QUALITY_SCORECARD.md`
312. `docs/07-radio-isp-diagnostics/CLOUD_REGION_LATENCY_AWS_GCP_AZURE.md`
313. `docs/07-radio-isp-diagnostics/CDN_EDGE_CACHE_HIT_MISS_PROBE.md`
314. `docs/07-radio-isp-diagnostics/STREAMING_4K_8K_HDR_BITRATE_CALC.md`
315. `docs/07-radio-isp-diagnostics/MULTI_DEVICE_HOUSEHOLD_CAPACITY.md`
316. `docs/07-radio-isp-diagnostics/AI_NETWORK_COPILOT_PROMPT_SPEC.md`
317. `docs/07-radio-isp-diagnostics/VISION_ROUTER_LED_OCR_DIAGNOSTICS.md`
318. `docs/07-radio-isp-diagnostics/AUTOMATED_REMEDIATION_CHECKLIST.md`
319. `docs/07-radio-isp-diagnostics/ISP_SUPPORT_TICKET_PDF_TEMPLATE.md`
320. `docs/07-radio-isp-diagnostics/REGULATORY_COMPLAINT_EVIDENCE_PACK.md`

### Folder 08: Telemetry Schema, Analytics & Open Data (`docs/08-telemetry-open-data/` — 40 files)
321. `docs/08-telemetry-open-data/TEST_RESULT_CANONICAL_SCHEMA_V3.md`
322. `docs/08-telemetry-open-data/TIMESERIES_SAMPLE_ARRAY_FORMAT.md`
323. `docs/08-telemetry-open-data/PER_STREAM_METRICS_BREAKDOWN.md`
324. `docs/08-telemetry-open-data/TCP_INFO_KERNEL_SNAPSHOT_SCHEMA.md`
325. `docs/08-telemetry-open-data/RADIO_CONTEXT_ENVELOPE_SCHEMA.md`
326. `docs/08-telemetry-open-data/GEO_PRECISION_HEX_H3_AGGREGATION.md`
327. `docs/08-telemetry-open-data/IP_ANONYMIZATION_TRUNCATION_SPEC.md`
328. `docs/08-telemetry-open-data/DEVICE_FINGERPRINT_SALTED_HASH.md`
329. `docs/08-telemetry-open-data/CLIENT_CLOCK_MONOTONIC_METADATA.md`
330. `docs/08-telemetry-open-data/TEST_ABORT_REASON_TAXONOMY.md`
331. `docs/08-telemetry-open-data/ERROR_CODE_REGISTRY_NET_001_999.md`
332. `docs/08-telemetry-open-data/OFFLINE_QUEUE_SYNC_BATCH_PROTOCOL.md`
333. `docs/08-telemetry-open-data/IDEMPOTENCY_UUID_V7_DEDUPLICATION.md`
334. `docs/08-telemetry-open-data/PROTOBUF_WIRE_FORMAT_SPEC.md`
335. `docs/08-telemetry-open-data/JSON_EXPORT_PUBLIC_API_FORMAT.md`
336. `docs/08-telemetry-open-data/PARQUET_OPEN_DATASET_EXPORT.md`
337. `docs/08-telemetry-open-data/MLAB_BIGQUERY_SCHEMA_COMPATIBILITY.md`
338. `docs/08-telemetry-open-data/OUTLIER_REJECTION_FRAUD_FILTER.md`
339. `docs/08-telemetry-open-data/EMULATOR_AND_ROOTED_DEVICE_TAGGING.md`
340. `docs/08-telemetry-open-data/LOOPBACK_AND_LOCALHOST_SPOOF_GUARD.md`
341. `docs/08-telemetry-open-data/CRYPTOGRAPHIC_RESULT_SIGNATURE.md`
342. `docs/08-telemetry-open-data/PUBLIC_VERIFICATION_URL_SPEC.md`
343. `docs/08-telemetry-open-data/ISP_LEADERBOARD_INDEX_METHODOLOGY.md`
344. `docs/08-telemetry-open-data/MEDIAN_VS_MEAN_REPORTING_POLICY.md`
345. `docs/08-telemetry-open-data/CONFIDENCE_WEIGHTED_CITY_RANKINGS.md`
346. `docs/08-telemetry-open-data/5G_AVAILABILITY_AND_SPEED_INDEX.md`
347. `docs/08-telemetry-open-data/CONSISTENCY_SCORE_THRESHOLD_MATH.md`
348. `docs/08-telemetry-open-data/HISTORICAL_TREND_REGRESSION_ENGINE.md`
349. `docs/08-telemetry-open-data/SCHEDULED_BACKGROUND_TEST_QUOTAS.md`
350. `docs/08-telemetry-open-data/USER_OPT_IN_TELEMETRY_CONTROLS.md`
351. `docs/08-telemetry-open-data/GDPR_RIGHT_TO_ERASURE_PIPELINE.md`
352. `docs/08-telemetry-open-data/DATA_RETENTION_TTL_POLICIES.md`
353. `docs/08-telemetry-open-data/WEBHOOK_REALTIME_ALERT_PAYLOAD.md`
354. `docs/08-telemetry-open-data/PROMETHEUS_EXPORTER_ENTERPRISE.md`
355. `docs/08-telemetry-open-data/GRAFANA_DASHBOARD_JSON_SPEC.md`
356. `docs/08-telemetry-open-data/HOME_ASSISTANT_MQTT_INTEGRATION.md`
357. `docs/08-telemetry-open-data/ZAPIER_MAKE_AUTOMATION_TRIGGERS.md`
358. `docs/08-telemetry-open-data/CSV_EXCEL_LOCALE_SEPARATOR_RULES.md`
359. `docs/08-telemetry-open-data/AUDIT_TRAIL_HASH_VERIFICATION.md`
360. `docs/08-telemetry-open-data/OPEN_SCIENCE_REPRODUCIBILITY.md`

### Folder 09: UI/UX, Accessibility & Data Visualization (`docs/09-ui-ux-visualization/` — 40 files)
361. `docs/09-ui-ux-visualization/DESIGN_SYSTEM_OBSIDIAN_TELEMETRY.md`
362. `docs/09-ui-ux-visualization/COLOR_TOKENS_WCAG_AAA_CONTRAST.md`
363. `docs/09-ui-ux-visualization/TABULAR_NUMERALS_MONOSPACE_TYPE.md`
364. `docs/09-ui-ux-visualization/LOGARITHMIC_GAUGE_SCALE_1M_10G.md`
365. `docs/09-ui-ux-visualization/GAUGE_NEEDLE_SPRING_PHYSICS.md`
366. `docs/09-ui-ux-visualization/PHASE_TRANSITION_ANIMATIONS.md`
367. `docs/09-ui-ux-visualization/LIVE_JITTER_WAVEFORM_GRAPH.md`
368. `docs/09-ui-ux-visualization/BUFFERBLOAT_GRADE_BADGE_SYSTEM.md`
369. `docs/09-ui-ux-visualization/SERVER_PICKER_LATENCY_SORT_UI.md`
370. `docs/09-ui-ux-visualization/CONNECTION_TOPOLOGY_CARD_SPEC.md`
371. `docs/09-ui-ux-visualization/HISTORY_TIMELINE_FILTER_SEARCH.md`
372. `docs/09-ui-ux-visualization/EMPTY_STATE_CANVAS_RADAR_SPEC.md`
373. `docs/09-ui-ux-visualization/DIAGNOSTICS_HUB_INFORMATION_ARCH.md`
374. `docs/09-ui-ux-visualization/LIVE_RAM_ROM_VITALS_CARD_UX.md`
375. `docs/09-ui-ux-visualization/AI_COPILOT_BOTTOM_SHEET_UX.md`
376. `docs/09-ui-ux-visualization/SHAREABLE_RESULT_CARD_LAYOUTS.md`
377. `docs/09-ui-ux-visualization/QR_CODE_VERIFICATION_BADGE.md`
378. `docs/09-ui-ux-visualization/DARK_MODE_OLED_PURE_BLACK_OPT.md`
379. `docs/09-ui-ux-visualization/DYNAMIC_COLOR_MATERIAL_YOU_RULES.md`
380. `docs/09-ui-ux-visualization/TABLET_FOLDABLE_TWO_PANE_LAYOUT.md`
381. `docs/09-ui-ux-visualization/LANDSCAPE_ORIENTATION_COMPACT_UI.md`
382. `docs/09-ui-ux-visualization/TALKBACK_SCREEN_READER_LIVE_REGION.md`
383. `docs/09-ui-ux-visualization/COLORBLIND_SAFE_PALETTE_DEUTERANOPIA.md`
384. `docs/09-ui-ux-visualization/REDUCED_MOTION_ACCESSIBILITY_MODE.md`
385. `docs/09-ui-ux-visualization/FONT_SCALING_200_PERCENT_AUDIT.md`
386. `docs/09-ui-ux-visualization/HAPTIC_ACCESSIBILITY_CUES.md`
387. `docs/09-ui-ux-visualization/ERROR_STATE_RECOVERY_BANNERS.md`
388. `docs/09-ui-ux-visualization/OFFLINE_NO_INTERNET_DIAGNOSTIC_UI.md`
389. `docs/09-ui-ux-visualization/DATA_USAGE_WARNING_METERED_CELL.md`
390. `docs/09-ui-ux-visualization/ONBOARDING_PERMISSIONS_RATIONALE.md`
391. `docs/09-ui-ux-visualization/LOCATION_PERMISSION_WIFI_SSID_FLOW.md`
392. `docs/09-ui-ux-visualization/PHONE_STATE_PERMISSION_5G_FLOW.md`
393. `docs/09-ui-ux-visualization/NOTIFICATION_PERMISSION_MONITOR_FLOW.md`
394. `docs/09-ui-ux-visualization/PRO_SUBSCRIPTION_PAYWALL_UX.md`
395. `docs/09-ui-ux-visualization/SETTINGS_ADVANCED_EXPERT_TOGGLES.md`
396. `docs/09-ui-ux-visualization/CUSTOM_TEST_DURATION_SLIDER.md`
397. `docs/09-ui-ux-visualization/SINGLE_VS_MULTI_CONNECTION_TOGGLE.md`
398. `docs/09-ui-ux-visualization/IPV4_IPV6_PREFERRED_SELECTOR.md`
399. `docs/09-ui-ux-visualization/APP_ICON_ADAPTIVE_MONOCHROME.md`
400. `docs/09-ui-ux-visualization/PLAY_STORE_SCREENSHOT_SPEC.md`

### Folder 10: Calibration, Verification & Lab Testing (`docs/10-calibration-qa-lab/` — 45 files)
401. `docs/10-calibration-qa-lab/LINUX_TC_NETEM_IMPAIRMENT_LAB.md`
402. `docs/10-calibration-qa-lab/TOKEN_BUCKET_FILTER_TBF_ACCURACY.md`
403. `docs/10-calibration-qa-lab/HTB_HIERARCHICAL_SHAPING_TESTS.md`
404. `docs/10-calibration-qa-lab/SYNTHETIC_LATENCY_JITTER_PROFILES.md`
405. `docs/10-calibration-qa-lab/SYNTHETIC_PACKET_LOSS_PROFILES.md`
406. `docs/10-calibration-qa-lab/SYNTHETIC_BUFFERBLOAT_QUEUE_SIM.md`
407. `docs/10-calibration-qa-lab/IPERF3_REFERENCE_PARITY_BENCHMARK.md`
408. `docs/10-calibration-qa-lab/NDT7_REFERENCE_PARITY_BENCHMARK.md`
409. `docs/10-calibration-qa-lab/CLOUDFLARE_SPEED_PARITY_BENCHMARK.md`
410. `docs/10-calibration-qa-lab/ACCURACY_TOLERANCE_PLUS_MINUS_2PCT.md`
411. `docs/10-calibration-qa-lab/MOCK_WEBSERVER_DETERMINISTIC_TESTS.md`
412. `docs/10-calibration-qa-lab/OKHTTP_INTERCEPTOR_FAULT_INJECTION.md`
413. `docs/10-calibration-qa-lab/MID_TEST_WIFI_TO_5G_HANDOFF_TEST.md`
414. `docs/10-calibration-qa-lab/AIRPLANE_MODE_ABORT_RECOVERY_TEST.md`
415. `docs/10-calibration-qa-lab/CAPTIVE_PORTAL_REDIRECT_QA.md`
416. `docs/10-calibration-qa-lab/IPV6_ONLY_NAT64_LAB_VALIDATION.md`
417. `docs/10-calibration-qa-lab/LOW_RAM_4GB_EMULATOR_STRESS_TEST.md`
418. `docs/10-calibration-qa-lab/50_CONSECUTIVE_TESTS_SOAK_SUITE.md`
419. `docs/10-calibration-qa-lab/BACKGROUND_TRIM_MEMORY_TEST_MATRIX.md`
420. `docs/10-calibration-qa-lab/R8_RELEASE_BUILD_INSTRUMENTED_QA.md`
421. `docs/10-calibration-qa-lab/ROOM_MIGRATION_INTEGRITY_TESTS.md`
422. `docs/10-calibration-qa-lab/BILLING_LEDGER_TAMPER_TESTS.md`
423. `docs/10-calibration-qa-lab/PDF_EXPORT_RENDER_VERIFICATION.md`
424. `docs/10-calibration-qa-lab/COMPOSE_UI_TEST_TAG_COVERAGE.md`
425. `docs/10-calibration-qa-lab/SCREENSHOT_REGRESSION_PAPARAZZI.md`
426. `docs/10-calibration-qa-lab/MACROBENCHMARK_FRAME_TIMING_CI.md`
427. `docs/10-calibration-qa-lab/BATTERY_HISTORIAN_ENERGY_AUDIT.md`
428. `docs/10-calibration-qa-lab/THERMAL_SUSTAINED_1GBPS_TEST.md`
429. `docs/10-calibration-qa-lab/FIREBASE_TEST_LAB_DEVICE_MATRIX.md`
430. `docs/10-calibration-qa-lab/LOW_END_SOC_HELIO_SNAPDRAGON_4.md`
431. `docs/10-calibration-qa-lab/FLAGSHIP_10GBPS_WIFI7_USB_ETH_QA.md`
432. `docs/10-calibration-qa-lab/STARLINK_FIELD_VALIDATION_PROTOCOL.md`
433. `docs/10-calibration-qa-lab/HIGH_SPEED_RAIL_DOPPLER_HANDOFF.md`
434. `docs/10-calibration-qa-lab/VPN_SPLIT_TUNNEL_QA_MATRIX.md`
435. `docs/10-calibration-qa-lab/PRIVATE_DNS_ADGUARD_NEXTDNS_QA.md`
436. `docs/10-calibration-qa-lab/PROGUARD_SERIALIZATION_CRASH_TEST.md`
437. `docs/10-calibration-qa-lab/CLOCK_JUMP_NTP_STEP_RESILIENCE.md`
438. `docs/10-calibration-qa-lab/DISK_FULL_ENOSPC_GRACEFUL_DEGRADE.md`
439. `docs/10-calibration-qa-lab/PERMISSION_REVOKED_MID_SESSION_QA.md`
440. `docs/10-calibration-qa-lab/WORKMANAGER_DOZE_EXPEDITED_QA.md`
441. `docs/10-calibration-qa-lab/WIDGET_UPDATE_LATENCY_QA.md`
442. `docs/10-calibration-qa-lab/DEEP_LINK_INTENT_FUZZING.md`
443. `docs/10-calibration-qa-lab/LOCALIZATION_RTL_ARABIC_HEBREW_QA.md`
444. `docs/10-calibration-qa-lab/ACCESSIBILITY_SCANNER_ZERO_WARN.md`
445. `docs/10-calibration-qa-lab/PRE_RELEASE_SIGN_OFF_GATE.md`

### Folder 11: Security, Anti-Abuse & Play Store Compliance (`docs/11-security-play-compliance/` — 40 files)
446. `docs/11-security-play-compliance/GOOGLE_PLAY_DATA_SAFETY_FORM.md`
447. `docs/11-security-play-compliance/GOOGLE_PLAY_PERMISSIONS_DECLARATION.md`
448. `docs/11-security-play-compliance/ACCESS_FINE_LOCATION_JUSTIFICATION.md`
449. `docs/11-security-play-compliance/FOREGROUND_SERVICE_DATA_SYNC_SPEC.md`
450. `docs/11-security-play-compliance/PLAY_VITALS_CRASH_ANR_THRESHOLDS.md`
451. `docs/11-security-play-compliance/PLAY_VITALS_MEMORY_POLICY_AUDIT.md`
452. `docs/11-security-play-compliance/TARGET_SDK_36_BEHAVIOR_CHANGES.md`
453. `docs/11-security-play-compliance/16KB_PAGE_SIZE_PLAY_COMPLIANCE.md`
454. `docs/11-security-play-compliance/NETWORK_SECURITY_CONFIG_XML.md`
455. `docs/11-security-play-compliance/CLEARTEXT_TRAFFIC_PROHIBITION.md`
456. `docs/11-security-play-compliance/TLS_CERTIFICATE_PINNING_ROTATION.md`
457. `docs/11-security-play-compliance/TEST_SERVER_SSRF_PREVENTION.md`
458. `docs/11-security-play-compliance/CUSTOM_SERVER_URL_ALLOWLISTING.md`
459. `docs/11-security-play-compliance/BANDWIDTH_AMPLIFICATION_ABUSE_GUARD.md`
460. `docs/11-security-play-compliance/PROOF_OF_WORK_CLIENT_CHALLENGE.md`
461. `docs/11-security-play-compliance/TOKEN_BUCKET_PER_IP_RATE_LIMIT.md`
462. `docs/11-security-play-compliance/HMAC_SIGNED_TELEMETRY_PAYLOADS.md`
463. `docs/11-security-play-compliance/REPLAY_ATTACK_NONCE_WINDOW.md`
464. `docs/11-security-play-compliance/WIFI_SSID_BSSID_HASHING_PRIVACY.md`
465. `docs/11-security-play-compliance/GPS_COORDINATE_FUZZING_1KM_GRID.md`
466. `docs/11-security-play-compliance/IP_ADDRESS_ZERO_RETENTION_POLICY.md`
467. `docs/11-security-play-compliance/AI_COPILOT_PII_REDACTION_FILTER.md`
468. `docs/11-security-play-compliance/GEMINI_API_KEY_PROXY_PROTECTION.md`
469. `docs/11-security-play-compliance/PDF_EXPORTER_PATH_TRAVERSAL_GUARD.md`
470. `docs/11-security-play-compliance/FILEPROVIDER_URI_PERMISSION_SCOPE.md`
471. `docs/11-security-play-compliance/SQLITE_INJECTION_ROOM_AUDIT.md`
472. `docs/11-security-play-compliance/LOG_REDACTION_SENSITIVE_HEADERS.md`
473. `docs/11-security-play-compliance/DEPENDENCY_CVE_RENOVATE_POLICY.md`
474. `docs/11-security-play-compliance/REPRODUCIBLE_BUILDS_SIGNING_KEY.md`
475. `docs/11-security-play-compliance/PLAY_APP_SIGNING_KEY_UPGRADE.md`
476. `docs/11-security-play-compliance/SUBSCRIPTION_RECEIPT_VERIFICATION.md`
477. `docs/11-security-play-compliance/REFUND_AND_ENTITLEMENT_REVOCATION.md`
478. `docs/11-security-play-compliance/INDIA_DPDP_ACT_2023_COMPLIANCE.md`
479. `docs/11-security-play-compliance/EU_DIGITAL_SERVICES_ACT_NOTES.md`
480. `docs/11-security-play-compliance/TELECOM_REGULATOR_DATA_SHARING.md`
481. `docs/11-security-play-compliance/OPEN_SOURCE_ATTRIBUTION_SCREEN.md`
482. `docs/11-security-play-compliance/SECURITY_TXT_RFC_9116.md`
483. `docs/11-security-play-compliance/BUG_BOUNTY_SCOPE_SPEED_NODES.md`
484. `docs/11-security-play-compliance/INCIDENT_NOTIFICATION_72H_SLA.md`
485. `docs/11-security-play-compliance/ANNUAL_PENTEST_REMEDIATION_LOG.md`

### Folder 12: Runbooks, ADRs & GitHub Workflows (`docs/12-runbooks-adrs/` & `.github/` — 40 files)
486. `docs/12-runbooks-adrs/ADR-0002-OKHTTP-OVER-CRONET-DEFAULT.md`
487. `docs/12-runbooks-adrs/ADR-0003-KOTLINX-SERIALIZATION-OVER-MOSHI.md`
488. `docs/12-runbooks-adrs/ADR-0004-CANVAS-GAUGE-OVER-LOTTIE-RASTER.md`
489. `docs/12-runbooks-adrs/ADR-0005-ROOM-WAL-TRUNCATE-COMPACTION.md`
490. `docs/12-runbooks-adrs/ADR-0006-MULTI-STREAM-ADAPTIVE-SCALING.md`
491. `docs/12-runbooks-adrs/ADR-0007-BUFFERBLOAT-LOADED-PING-METHOD.md`
492. `docs/12-runbooks-adrs/ADR-0008-IPV6-HAPPY-EYEBALLS-RACING.md`
493. `docs/12-runbooks-adrs/ADR-0009-APPEND-ONLY-BILLING-LEDGER.md`
494. `docs/12-runbooks-adrs/ADR-0010-ZERO-LEAKCANARY-IN-RELEASE-APK.md`
495. `docs/12-runbooks-adrs/RUNBOOK-01-THROUGHPUT-UNDERREPORTING.md`
496. `docs/12-runbooks-adrs/RUNBOOK-02-BUFFERBLOAT-FALSE-POSITIVES.md`
497. `docs/12-runbooks-adrs/RUNBOOK-03-SERVER-NODE-SATURATION.md`
498. `docs/12-runbooks-adrs/RUNBOOK-04-ANYCAST-BGP-BLACKHOLE.md`
499. `docs/12-runbooks-adrs/RUNBOOK-05-TLS-CERT-EXPIRATION.md`
500. `docs/12-runbooks-adrs/RUNBOOK-06-PLAY-VITALS-RAM-SPIKE.md`
501. `docs/12-runbooks-adrs/RUNBOOK-07-DEX-SHRINK-REGRESSION.md`
502. `docs/12-runbooks-adrs/RUNBOOK-08-ROOM-WAL-BLOAT-INCIDENT.md`
503. `docs/12-runbooks-adrs/RUNBOOK-09-5G-TELEPHONY-PERMISSION-CRASH.md`
504. `docs/12-runbooks-adrs/RUNBOOK-10-ISP-TRANSPARENT-PROXY-INFLATION.md`
505. `docs/12-runbooks-adrs/RUNBOOK-11-CLOUDFLARE-META-ENDPOINT-CHANGE.md`
506. `docs/12-runbooks-adrs/RUNBOOK-12-WORKMANAGER-BATTERY-DRAIN.md`
507. `docs/12-runbooks-adrs/RUNBOOK-13-PDF-EXPORT-OUT-OF-SPACE.md`
508. `docs/12-runbooks-adrs/RUNBOOK-14-BILLING-WEBHOOK-DESYNC.md`
509. `docs/12-runbooks-adrs/RUNBOOK-15-DDOS-FLOOD-ON-TEST-NODES.md`
510. `.github/ISSUE_TEMPLATE/measurement_accuracy_bug.md`
511. `.github/ISSUE_TEMPLATE/bufferbloat_jitter_anomaly.md`
512. `.github/ISSUE_TEMPLATE/server_node_outage.md`
513. `.github/ISSUE_TEMPLATE/ram_rom_vitals_regression.md`
514. `.github/ISSUE_TEMPLATE/isp_throttling_report.md`
515. `.github/PULL_REQUEST_TEMPLATE/protocol_or_math_change.md`
516. `.github/PULL_REQUEST_TEMPLATE/memory_or_dex_optimization.md`
517. `.github/workflows/r8_dex_and_apk_size_gate.yml`
518. `.github/workflows/16kb_page_alignment_check.yml`
519. `.github/workflows/netem_accuracy_benchmark.yml`
520. `.github/workflows/android_unit_and_robolectric.yml`
521. `.github/workflows/play_internal_track_deploy.yml`
522. `.github/workflows/server_directory_schema_lint.yml`
523. `.github/workflows/markdown_link_and_lint.yml`
524. `.github/workflows/dependency_sbom_audit.yml`
525. `.github/workflows/nightly_soak_memory_profiler.yml`

---

## 4. Automated Cleanup & Scaffolding Usage

Run `bash scripts/organize_speedtest_docs.sh` (or `--dry-run` first) from the repository root to verify zero RPG/cultivation files remain and scaffold any missing manifest entries without overwriting existing tailored specifications.
