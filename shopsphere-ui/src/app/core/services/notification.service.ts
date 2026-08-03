import { Injectable, inject } from '@angular/core';
import { MatSnackBar } from '@angular/material/snack-bar';

import { ApiError } from '../http/api-error';

@Injectable({ providedIn: 'root' })
export class NotificationService {
  private readonly snackBar = inject(MatSnackBar);

  showError(apiError: ApiError): void {
    this.snackBar.open(apiError.message, 'Dismiss', {
      duration: 6000,
      panelClass:
        apiError.category === 'infrastructure' ? ['notification-error'] : ['notification-unknown'],
    });
  }

  showSuccess(message: string): void {
    this.snackBar.open(message, undefined, {
      duration: 3000,
      panelClass: ['notification-success'],
    });
  }
}
