import { CurrencyPipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { RouterLink } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatSlideToggleModule } from '@angular/material/slide-toggle';

import { ProductService } from '../product.service';

@Component({
  selector: 'app-catalog-list',
  standalone: true,
  imports: [
    CurrencyPipe,
    RouterLink,
    MatButtonModule,
    MatCardModule,
    MatFormFieldModule,
    MatInputModule,
    MatProgressBarModule,
    MatSlideToggleModule,
  ],
  templateUrl: './catalog-list.component.html',
  styleUrl: './catalog-list.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CatalogListComponent {
  private readonly productService = inject(ProductService);

  readonly filters = this.productService.filters;
  readonly products = this.productService.products;
  readonly loading = this.productService.loading;
  readonly loadingMore = this.productService.loadingMore;
  readonly hasMore = this.productService.hasMore;
  readonly isEmpty = this.productService.isEmpty;

  onCategoryInput(event: Event): void {
    this.productService.setCategory((event.target as HTMLInputElement).value);
  }

  onMinPriceInput(event: Event): void {
    const value = parseNumberOrNull((event.target as HTMLInputElement).value);
    this.productService.setPriceRange(value, this.filters().maxPrice);
  }

  onMaxPriceInput(event: Event): void {
    const value = parseNumberOrNull((event.target as HTMLInputElement).value);
    this.productService.setPriceRange(this.filters().minPrice, value);
  }

  onInStockToggle(checked: boolean): void {
    this.productService.setInStockOnly(checked);
  }

  loadMore(): void {
    this.productService.loadMore();
  }
}

function parseNumberOrNull(value: string): number | null {
  if (value.trim() === '') {
    return null;
  }
  const parsed = Number(value);
  return Number.isNaN(parsed) ? null : parsed;
}
