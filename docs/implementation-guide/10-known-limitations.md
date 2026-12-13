# 10 — Known Limitations

1. **Fixed-Window Rate Limiting**: `RateLimitService` uses a 60-second fixed-window counter (`INCR` + `EXPIRE`), which allows boundary bursts between consecutive minute windows.
2. **Kafka Configuration Sync**: `GatewayConfigurationKafkaPublisher` logs failures via SLF4J; missed Kafka events are repaired by `@Scheduled` periodic reconciliation in `GatewayConfigurationLoader` (every `60000ms` by default).
3. **Local Port Override**: Smart Gateway defaults to `8080`, which is occupied locally by an unrelated container, requiring `--server.port=8083`.
4. **External Production Deployment**: Production profile validation (`ProductionConfigValidator`) and SSRF protection (`DestinationSecurityPolicy`, `SsrfDnsResolver`) are unit-tested, but external cloud deployment is not yet live-tested.
5. **Redis Idempotency Crash Window**: Gateway acquires a `PROCESSING` lock via Redis `SET NX EX` before forwarding `POST` requests. If the backend succeeds but Gateway crashes or fails before `completeScript` saves the `COMPLETED` response, the key remains `PROCESSING` until TTL expiry, after which a retry may execute the backend again. Thus, GateKeeper provides at-least-once backend execution rather than exactly-once; upstream backend idempotency is required if repeated business execution must be prevented.
