import { DatePipe } from '@angular/common';
import { Component, computed, input, output, signal } from '@angular/core';
import {
  AbstractControl,
  FormControl,
  FormGroup,
  ReactiveFormsModule,
  ValidationErrors,
  Validators,
} from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatRadioModule } from '@angular/material/radio';
import { CaseDetail, Decision } from '../../core/api/models';
import { L } from '../../core/i18n/labels';

export interface ManualDecision {
  decision: Decision;
  comment: string;
}

function minTrimmed(min: number) {
  return (c: AbstractControl<string>): ValidationErrors | null =>
    (c.value ?? '').trim().length >= min ? null : { minTrimmed: true };
}

/** Confirm / override / manual decision / decided summary (PRD 9.2, AC-44..47). */
@Component({
  selector: 'app-action-bar',
  imports: [
    DatePipe,
    MatButtonModule,
    MatFormFieldModule,
    MatIconModule,
    MatInputModule,
    MatRadioModule,
    ReactiveFormsModule,
  ],
  template: `
    @if (detail().decision; as d) {
      <section class="card decided" aria-live="polite">
        <h2>{{ L.detail.decided }}</h2>
        <dl>
          <dt>{{ L.detail.decisionChoice }}</dt>
          <dd>{{ L.decision[d.final] }}</dd>
          <dt>{{ L.detail.source }}</dt>
          <dd>{{ L.source[d.source] }}</dd>
          @if (d.comment) {
            <dt>{{ L.detail.comment }}</dt>
            <dd>{{ d.comment }}</dd>
          }
          <dt>{{ L.detail.decidedAt }}</dt>
          <dd>{{ d.decidedAt | date: 'dd.MM.yyyy HH:mm' }}</dd>
        </dl>
      </section>
    } @else {
      <section class="card actions">
        @if (detail().latestEvaluation?.proposedDecision; as proposed) {
          <p>
            {{ L.detail.proposed }}:
            <strong>{{ detail().latestEvaluation?.proposalLabel ?? L.decision[proposed] }}</strong>
          </p>
        }
        @if (detail().actions.canRetry) {
          <button mat-stroked-button type="button" (click)="retry.emit()" [disabled]="busy()">
            <mat-icon>refresh</mat-icon>{{ L.detail.retry }}
          </button>
        }
        @if (showConfirm()) {
          <div class="row">
            <button mat-flat-button type="button" (click)="confirm.emit()" [disabled]="busy()">
              {{ L.detail.confirm }}
            </button>
            <button mat-stroked-button type="button" (click)="changing.set(true)" [disabled]="busy()">
              {{ L.detail.change }}
            </button>
          </div>
        }
        @if (showDecisionForm()) {
          <form [formGroup]="form" (ngSubmit)="save()" novalidate class="decision-form">
            <span id="decision-label" class="label">{{ L.detail.decisionChoice }}</span>
            <mat-radio-group formControlName="decision" aria-labelledby="decision-label" class="radios">
              @for (option of options; track option) {
                <mat-radio-button [value]="option">{{ L.decision[option] }}</mat-radio-button>
              }
            </mat-radio-group>
            @if (submitted() && form.controls.decision.invalid) {
              <span class="error" role="alert">{{ L.errors.decisionRequired }}</span>
            }
            <mat-form-field appearance="outline" class="full-width">
              <mat-label>{{ L.detail.comment }}</mat-label>
              <textarea matInput formControlName="comment" rows="3"></textarea>
              <mat-hint>{{ L.detail.commentHint }}</mat-hint>
              <mat-error>{{ L.errors.commentMin }}</mat-error>
            </mat-form-field>
            <div class="row">
              <button mat-flat-button type="submit" [disabled]="busy()">{{ L.detail.save }}</button>
              @if (changing()) {
                <button mat-button type="button" (click)="changing.set(false)">{{ L.detail.cancel }}</button>
              }
            </div>
          </form>
        }
      </section>
    }
  `,
  styles: `
    .actions, .decision-form { display: flex; flex-direction: column; gap: 12px; }
    .row { display: flex; gap: 12px; flex-wrap: wrap; }
    .radios { display: flex; flex-direction: column; }
    .label { font-weight: 600; }
    .error { color: #c23b3b; font-size: 13px; }
    dl { display: grid; grid-template-columns: auto 1fr; gap: 4px 12px; margin: 0; }
    dt { font-weight: 600; }
    dd { margin: 0; }
  `,
})
export class ActionBar {
  readonly detail = input.required<CaseDetail>();
  readonly busy = input(false);
  readonly confirm = output<void>();
  readonly decide = output<ManualDecision>();
  readonly retry = output<void>();

  protected readonly L = L;
  protected readonly options: Decision[] = ['ACCEPTED', 'REJECTED', 'PARTIAL_REFUND'];
  protected readonly changing = signal(false);
  protected readonly submitted = signal(false);

  readonly form = new FormGroup({
    decision: new FormControl<Decision | null>(null, Validators.required),
    comment: new FormControl('', { nonNullable: true, validators: minTrimmed(10) }),
  });

  protected readonly showConfirm = computed(
    () => this.detail().actions.canConfirm && !this.changing(),
  );
  protected readonly showDecisionForm = computed(() => {
    const a = this.detail().actions;
    return a.canDecide && (!a.canConfirm || this.changing());
  });

  protected save(): void {
    this.submitted.set(true);
    this.form.markAllAsTouched();
    if (this.form.invalid) return;
    const v = this.form.getRawValue();
    this.decide.emit({ decision: v.decision!, comment: v.comment.trim() });
  }
}
