import { Component, input } from '@angular/core';
import { MatIconModule } from '@angular/material/icon';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { PIPELINE_STEPS, StepStates } from '../core/progress/case-progress.service';
import { L } from '../core/i18n/labels';

/** Vertical step list: Analiza zdjęcia → Reguły → Jev → Propozycja decyzji. */
@Component({
  selector: 'app-progress-steps',
  imports: [MatIconModule, MatProgressSpinnerModule],
  template: `
    <ol class="steps" [attr.aria-label]="L.detail.progress" aria-live="polite">
      @for (step of order; track step) {
        @let state = steps()[step];
        <li [class]="'step--' + state" [attr.aria-current]="state === 'RUNNING' ? 'step' : null">
          @switch (state) {
            @case ('RUNNING') {
              <mat-spinner diameter="20" aria-hidden="true" />
            }
            @case ('DONE') {
              <mat-icon aria-hidden="true">check_circle</mat-icon>
            }
            @case ('FAILED') {
              <mat-icon aria-hidden="true">error</mat-icon>
            }
            @case ('SKIPPED') {
              <mat-icon aria-hidden="true">remove_circle_outline</mat-icon>
            }
            @default {
              <mat-icon aria-hidden="true">radio_button_unchecked</mat-icon>
            }
          }
          <span>{{ L.steps[step] }}</span>
          <span class="muted">({{ L.stepState[state] }})</span>
        </li>
      }
    </ol>
  `,
})
export class ProgressSteps {
  readonly steps = input.required<StepStates>();
  protected readonly order = PIPELINE_STEPS;
  protected readonly L = L;
}
