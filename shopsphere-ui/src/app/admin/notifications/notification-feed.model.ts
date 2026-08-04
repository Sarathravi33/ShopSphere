export type ExecutorType = 'PLATFORM' | 'VIRTUAL';

/** notification-service's own record — matches SentNotification.java exactly. */
export interface SentNotification {
  orderId: number;
  customerId: string;
  channel: string;
  sentAt: string;
}

export interface MarketingBlastRequest {
  subscriberCount: number;
  executor: ExecutorType;
}

export interface BlastResult {
  subscriberCount: number;
  executorType: string;
  elapsedMillis: number;
}
