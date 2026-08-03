import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

@Component({
  selector: 'app-placeholder',
  standalone: true,
  template: `
    <div class="placeholder">
      <h1>{{ title }}</h1>
      <p>This screen lands in Phase {{ phase }} of ui-implementation-plan.md.</p>
    </div>
  `,
  styles: `
    .placeholder {
      padding: 24px;
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PlaceholderComponent {
  private readonly routeData = inject(ActivatedRoute).snapshot.data;

  readonly title = this.routeData['title'] as string;
  readonly phase = this.routeData['phase'] as string;
}
