/**
 * Settlement Jobs deliberately don't use a RunIdIncrementer (backend docs/adr/0026) —
 * the date IS the JobInstance identity, so re-running the same date after it's already
 * completed hits Spring Batch's JobInstanceAlreadyCompleteException, a correct refusal
 * to redo completed work, not a bug. A random date within roughly the last ~3 years
 * makes a collision with a date this demo has already run astronomically unlikely —
 * the same convention this project's own Postman collection prerequest script uses.
 */
export function generateFreshSettlementDate(): string {
  const daysBack = Math.floor(Math.random() * 1000) + 1;
  const candidate = new Date();
  candidate.setDate(candidate.getDate() - daysBack);
  return candidate.toISOString().slice(0, 10);
}
