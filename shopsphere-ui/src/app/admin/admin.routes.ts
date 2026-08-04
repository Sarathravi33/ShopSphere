import { Routes } from '@angular/router';

export const adminRoutes: Routes = [
  {
    path: 'inventory',
    loadComponent: () => import('./inventory/admin-inventory.component').then(m => m.AdminInventoryComponent),
  },
  { path: '', redirectTo: 'inventory', pathMatch: 'full' },
];
