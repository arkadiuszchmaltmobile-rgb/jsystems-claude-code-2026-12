import { Component, computed, input } from '@angular/core';
import { MatIconModule } from '@angular/material/icon';
import { CaseStatus } from '../core/api/models';
import { L } from '../core/i18n/labels';

const VARIANT: Record<CaseStatus, { css: string; icon: string }> = {
  PROCESSING: { css: 'processing', icon: 'hourglass_top' },
  READY_FOR_CONFIRMATION: { css: 'ready', icon: 'task_alt' },
  REQUIRES_HUMAN: { css: 'human', icon: 'person' },
  NEEDS_INFO: { css: 'info', icon: 'help' },
  DECIDED: { css: 'decided', icon: 'gavel' },
};

@Component({
  selector: 'app-status-badge',
  imports: [MatIconModule],
  template: `
    <span class="badge" [class]="'badge--' + variant().css">
      <mat-icon aria-hidden="true" inline>{{ variant().icon }}</mat-icon>{{ label() }}
    </span>
  `,
})
export class StatusBadge {
  readonly status = input.required<CaseStatus>();
  protected readonly variant = computed(() => VARIANT[this.status()]);
  protected readonly label = computed(() => L.status[this.status()]);
}
