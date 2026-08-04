# 0031. The /admin route guard is UI-only navigation, not a security boundary

## Context
Phase F6 (`ui-implementation-plan.md`) adds `/admin/inventory`, an operational screen
(create/decrement/release stock directly) that shouldn't clutter the default nav for a
typical shopper. The obvious implementation shape — a route guard gating `/admin` — is
also the exact shape a real access-control check would take, which creates a real risk
of misreading this as security if it isn't stated plainly.

**This backend has no authentication anywhere at all.** Every service — catalog,
cart, inventory, order, payment, shipping, notification, bulk-import, batch — accepts
every request with no login, no token, no per-user identity beyond the
frontend's own generated pseudo-`customerId` (`docs/adr/0028`'s Phase F0 note). There
is nothing for a frontend guard to actually secure here; anyone with `curl` and the
gateway's address already has full access to every endpoint this admin screen calls,
guard or no guard.

## Decision
`AdminModeService` (`shopsphere-ui/src/app/admin/admin-mode.service.ts`) is a
`sessionStorage`-persisted signal toggle, flipped by a plain switch in the toolbar.
`adminModeGuard` (`CanActivateFn`) reads it and redirects to `/` if it's off. Both
files' own doc comments, this ADR, and `ui-implementation-plan.md`'s Phase F6 section
all state the same thing: **this is navigation organization, not access control.**

## Why build it at all, if it's not security
Two real, non-security reasons:
- **Discoverability.** Without some gate, "Admin" would sit in the primary nav
  alongside Catalog/Cart/Orders — implying it's a normal shopper-facing feature,
  which it isn't. Hiding it behind an explicit, visible toggle keeps the default
  experience uncluttered without removing the screen.
- **Intent signaling for a future real implementation.** If this project ever adds
  real authentication (a genuine, separate piece of work — not a frontend concern
  alone), the shape of `/admin`'s routing (a guarded lazy-loaded area) is already
  right; only `adminModeGuard`'s internals would need to change, from "check a
  client-side toggle" to "check a real session/role." The route structure doesn't
  need rework, just the guard's implementation.

## Consequences
- Never reference `adminModeGuard` in any context implying it restricts *who* can
  reach `/admin` — it restricts nothing; a user (or a script) can trivially flip the
  toggle themselves, and every `/admin/inventory` API call it makes was already
  reachable directly against `inventory-service` with no guard involved at all.
- Any future PR touching this guard should re-read this ADR before "fixing" it to be
  "more secure" in a way that still lives entirely client-side (e.g., obfuscating the
  toggle, moving it to a "hidden" URL) — that would still not be security, just a
  worse version of the same non-security convenience, and would misrepresent what the
  change actually achieves.

## Alternatives rejected
- **No gating at all** — `/admin/inventory` listed in the primary nav like every other
  route: rejected because it misrepresents an operational tool as a shopper feature,
  the discoverability problem above.
- **A fake "login" screen (username/password checked client-side only)**: actively
  rejected — this would be worse than the toggle, not better: it *looks* like real
  authentication to anyone reading the code casually, while providing exactly zero
  additional protection (still client-side-only, still trivially bypassed), actively
  misleading about what it does.
