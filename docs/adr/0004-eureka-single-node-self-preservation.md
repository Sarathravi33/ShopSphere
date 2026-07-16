# 0004. Eureka: single-node registry, self-preservation disabled

## Context
`discovery-server` runs as a single Eureka node for local development. Eureka's default
behavior includes a "self-preservation mode" that stops evicting registered instances
once too many heartbeats are missed in a short window — a safeguard against a registry
wrongly wiping out its whole registry during a network partition.

## Decision
For local development only, set `eureka.server.enable-self-preservation: false` and
`eureka.server.eviction-interval-timer-in-ms: 5000`, and set
`eureka.client.register-with-eureka: false` / `fetch-registry: false` on the
discovery-server itself (it is the registry, not a client of one).

## Consequences
- Restarting a local service is reflected in the registry within ~5 seconds instead of
  waiting out Eureka's default 90-second self-preservation window — makes local
  iteration fast and the registry state trustworthy for a developer watching it.
- **This is explicitly wrong for a real deployment.** Self-preservation exists to
  protect a registry from evicting *healthy* instances during a transient network
  blip between the registry and its clients. Disabling it in a real multi-node
  deployment would mean a brief network partition looks identical to a mass outage, and
  the registry would evict everyone. If this project ever needs a "prod profile"
  discussion, `enable-self-preservation` flipping back to `true` (the default) is one of
  the concrete things that must change — not something to carry over from local dev by
  default.

## Alternatives rejected
- **Leave self-preservation on locally**: rejected for pure developer-experience
  reasons — with a single local instance restarting frequently during iteration, the
  90-second stale-instance window made the registry state confusing to reason about
  while developing. Not worth it for a single-node local setup with no real network
  partitions to protect against.
