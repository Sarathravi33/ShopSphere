import { Routes } from '@angular/router';

import { HomeComponent } from './pages/home/home.component';
import { PlaceholderComponent } from './pages/placeholder/placeholder.component';

export const routes: Routes = [
  { path: '', component: HomeComponent },
  {
    path: 'catalog',
    component: PlaceholderComponent,
    data: { title: 'Catalog', phase: 'F1' },
  },
  {
    path: 'cart',
    component: PlaceholderComponent,
    data: { title: 'Cart', phase: 'F2' },
  },
  {
    path: 'orders',
    component: PlaceholderComponent,
    data: { title: 'Orders', phase: 'F4 / F5' },
  },
  { path: '**', redirectTo: '' },
];
