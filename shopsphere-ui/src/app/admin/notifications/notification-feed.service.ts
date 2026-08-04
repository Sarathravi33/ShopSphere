import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { BlastResult, MarketingBlastRequest, SentNotification } from './notification-feed.model';

/**
 * Named NotificationFeedService, not NotificationService, deliberately — that name is
 * already taken by core/services/notification.service.ts (the MatSnackBar toast
 * wrapper from Phase F0); this is a completely different concern (an admin-facing
 * read-only feed client for notification-service).
 */
@Injectable({ providedIn: 'root' })
export class NotificationFeedService {
  private readonly http = inject(HttpClient);

  recent(): Observable<SentNotification[]> {
    return this.http.get<SentNotification[]>('/notification-service/api/notifications/recent');
  }

  marketingBlast(request: MarketingBlastRequest): Observable<BlastResult> {
    return this.http.post<BlastResult>('/notification-service/api/notifications/marketing-blast', request);
  }
}
