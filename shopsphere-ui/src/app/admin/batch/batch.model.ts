export interface JobRunSummary {
  jobName: string;
  executionId: number;
  status: string;
  exitCode: string;
  startTime: string | null;
  endTime: string | null;
}

/** Raw JDBC column names (batch-service's BatchController queries via NamedParameterJdbcTemplate.queryForList) — not camelCased, deliberately kept as the backend actually returns them. */
export interface SettlementRow {
  order_id: number;
  customer_id: string;
  items_subtotal: number;
  tax_amount: number;
  total_settled: number;
  settlement_run: string;
  settled_at: string;
}
