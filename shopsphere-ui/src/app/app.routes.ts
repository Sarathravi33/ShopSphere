import { Routes } from '@angular/router';

import { HomeComponent } from './pages/home/home.component';
import { PlaceholderComponent } from './pages/placeholder/placeholder.component';
import { productResolver } from './catalog/product-detail.resolver';

export const routes: Routes = [
  { path: '', component: HomeComponent },
  {
    path: 'catalog',
    loadComponent: () =>
      import('./catalog/catalog-list/catalog-list.component').then(m => m.CatalogListComponent),
  },
  {
    path: 'catalog/:sku',
    loadComponent: () =>
      import('./catalog/product-detail/product-detail.component').then(m => m.ProductDetailComponent),
    resolve: { product: productResolver },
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
