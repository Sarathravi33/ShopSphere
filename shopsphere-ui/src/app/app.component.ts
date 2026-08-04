import { Component, inject } from '@angular/core';
import { RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { MatToolbarModule } from '@angular/material/toolbar';
import { MatSidenavModule } from '@angular/material/sidenav';
import { MatListModule } from '@angular/material/list';
import { MatIconModule } from '@angular/material/icon';
import { MatBadgeModule } from '@angular/material/badge';
import { MatSlideToggleModule } from '@angular/material/slide-toggle';

import { AdminModeService } from './admin/admin-mode.service';
import { CartService } from './cart/cart.service';
import { CustomerIdService } from './core/services/customer-id.service';

@Component({
  selector: 'app-root',
  imports: [
    RouterOutlet,
    RouterLink,
    RouterLinkActive,
    MatToolbarModule,
    MatSidenavModule,
    MatListModule,
    MatIconModule,
    MatBadgeModule,
    MatSlideToggleModule,
  ],
  templateUrl: './app.component.html',
  styleUrl: './app.component.scss',
})
export class AppComponent {
  // Injected (not just imported) so the pseudo-identity is generated/persisted as soon
  // as the app bootstraps, per ui-implementation-plan.md §2 — every later phase's
  // cart/checkout calls reuse customerIdService.customerId.
  private readonly customerIdService = inject(CustomerIdService);

  // Injected eagerly too, so the toolbar's cart badge reflects the real server-side
  // cart from the moment the app loads, not only after the user visits /cart.
  protected readonly cartService = inject(CartService);

  // NOT a security control — see AdminModeService/adminModeGuard's own comments.
  protected readonly adminModeService = inject(AdminModeService);

  title = 'shopsphere-ui';
}
