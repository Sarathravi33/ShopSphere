import { Routes } from '@angular/router';

export const adminRoutes: Routes = [
  {
    path: 'inventory',
    loadComponent: () => import('./inventory/admin-inventory.component').then(m => m.AdminInventoryComponent),
  },
  {
    path: 'bulk-import',
    loadComponent: () =>
      import('./bulk-import/bulk-import-admin.component').then(m => m.BulkImportAdminComponent),
  },
  {
    path: 'batch',
    loadComponent: () => import('./batch/admin-batch.component').then(m => m.AdminBatchComponent),
  },
  {
    path: 'notifications',
    loadComponent: () =>
      import('./notifications/admin-notifications.component').then(m => m.AdminNotificationsComponent),
  },
  { path: '', redirectTo: 'inventory', pathMatch: 'full' },
];
