import { Routes } from '@angular/router';

import { HomeComponent } from './pages/home/home.component';
import { productResolver } from './catalog/product-detail.resolver';
import { orderConfirmationGuard } from './orders/order-confirmation.guard';
import { adminModeGuard } from './admin/admin-mode.guard';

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
    loadComponent: () => import('./cart/cart-page/cart-page.component').then(m => m.CartPageComponent),
  },
  {
    path: 'checkout',
    loadComponent: () => import('./checkout/checkout.component').then(m => m.CheckoutComponent),
  },
  {
    path: 'orders/:id',
    loadComponent: () =>
      import('./orders/order-status/order-status.component').then(m => m.OrderStatusComponent),
    canActivate: [orderConfirmationGuard],
  },
  {
    path: 'orders',
    loadComponent: () =>
      import('./orders/order-history/order-history.component').then(m => m.OrderHistoryComponent),
  },
  {
    path: 'admin',
    canActivate: [adminModeGuard],
    loadChildren: () => import('./admin/admin.routes').then(m => m.adminRoutes),
  },
  { path: '**', redirectTo: '' },
];
