import { PercentPipe } from '@angular/common';
import { Component, computed, inject, signal } from '@angular/core';
import { FormControl, FormGroup, ReactiveFormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatDatepickerModule } from '@angular/material/datepicker';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatTableModule } from '@angular/material/table';
import { format, isValid, max, parseISO, startOfDay, startOfYear } from 'date-fns';
import { CasesService } from '../../core/api/cases.service';
import { ConfigService } from '../../core/api/config.service';
import { OverrideStats, StatsRow } from '../../core/api/models';
import { problemMessage } from '../../core/api/problem';
import { L } from '../../core/i18n/labels';

/** Phase 3 override statistics (PRD 4.15, 9.5, AC-65). */
@Component({
  selector: 'app-stats',
  imports: [
    MatButtonModule,
    MatDatepickerModule,
    MatFormFieldModule,
    MatTableModule,
    PercentPipe,
    ReactiveFormsModule,
  ],
  template: `
    <h1>{{ L.stats.title }}</h1>
    <form [formGroup]="period" (ngSubmit)="load()" class="period">
      <mat-form-field appearance="outline">
        <mat-label>{{ L.stats.period }}</mat-label>
        <mat-date-range-input [rangePicker]="picker">
          <input matStartDate formControlName="from" [placeholder]="L.stats.from" />
          <input matEndDate formControlName="to" [placeholder]="L.stats.to" />
        </mat-date-range-input>
        <mat-datepicker-toggle matIconSuffix [for]="picker" />
        <mat-date-range-picker #picker />
      </mat-form-field>
      <button mat-flat-button type="submit">{{ L.stats.load }}</button>
    </form>

    @if (error(); as msg) {
      <p class="warning-text" role="alert">{{ msg }}</p>
    }

    @if (stats(); as s) {
      @if (s.total.decisions === 0) {
        <p class="muted">{{ L.stats.empty }}</p>
      }
      @for (section of sections(); track section.title) {
        <section class="card stats-section">
          <h2>{{ section.title }}</h2>
          <table mat-table [dataSource]="section.rows" class="data-table">
            <ng-container matColumnDef="key">
              <th mat-header-cell *matHeaderCellDef>{{ L.stats.key }}</th>
              <td mat-cell *matCellDef="let r">{{ row(r).key }}</td>
            </ng-container>
            <ng-container matColumnDef="decisions">
              <th mat-header-cell *matHeaderCellDef>{{ L.stats.decisions }}</th>
              <td mat-cell *matCellDef="let r">{{ row(r).decisions }}</td>
            </ng-container>
            <ng-container matColumnDef="overrides">
              <th mat-header-cell *matHeaderCellDef>{{ L.stats.overrides }}</th>
              <td mat-cell *matCellDef="let r">{{ row(r).overrides }}</td>
            </ng-container>
            <ng-container matColumnDef="share">
              <th mat-header-cell *matHeaderCellDef>{{ L.stats.share }}</th>
              <td mat-cell *matCellDef="let r">{{ row(r).share | percent: '1.0-1' }}</td>
            </ng-container>
            <tr mat-header-row *matHeaderRowDef="columns"></tr>
            <tr mat-row *matRowDef="let r; columns: columns"></tr>
          </table>
        </section>
      }
    }
  `,
  styles: `
    .period { display: flex; gap: 16px; align-items: flex-start; flex-wrap: wrap; }
    .stats-section { margin-bottom: 20px; }
  `,
})
export class Stats {
  private readonly cases = inject(CasesService);
  private readonly config = inject(ConfigService);

  protected readonly L = L;
  protected readonly columns = ['key', 'decisions', 'overrides', 'share'];
  protected readonly stats = signal<OverrideStats | null>(null);
  protected readonly error = signal<string | null>(null);
  private readonly reasonLabels = signal<Record<string, string>>({});

  readonly period = new FormGroup({
    from: new FormControl<Date | null>(null),
    to: new FormControl<Date | null>(null),
  });

  protected readonly sections = computed(() => {
    const s = this.stats();
    if (!s) return [];
    return [
      { title: L.stats.total, rows: [{ ...s.total, key: L.stats.total }] },
      { title: L.stats.byType, rows: s.byType.map((r) => ({ ...r, key: this.typeLabel(r.key) })) },
      {
        title: L.stats.byReasonCategory,
        rows: s.byReasonCategory.map((r) => ({ ...r, key: this.reasonLabels()[r.key] ?? r.key })),
      },
      { title: L.stats.byProduct, rows: s.byProduct },
    ];
  });

  constructor() {
    this.config.load().subscribe({
      next: (cfg) => {
        // decided_at uses the real clock while the business date may be earlier: end on the later of the two
        this.reasonLabels.set(
          Object.fromEntries(Object.values(cfg.reasonCategories).flat().map((o) => [o.value, o.label])),
        );
        const business = parseISO(cfg.businessDate);
        this.period.setValue({ from: startOfYear(business), to: max([business, startOfDay(new Date())]) });
        this.load();
      },
      error: (e: unknown) => this.error.set(problemMessage(e, L.errors.generic)),
    });
  }

  load(): void {
    const { from, to } = this.period.getRawValue();
    if (!from || !to || !isValid(from) || !isValid(to)) return;
    this.cases.overrideStats(format(from, 'yyyy-MM-dd'), format(to, 'yyyy-MM-dd')).subscribe({
      next: (s) => {
        this.stats.set(s);
        this.error.set(null);
      },
      error: (e: unknown) => this.error.set(problemMessage(e, L.errors.generic)),
    });
  }

  protected row(r: unknown): StatsRow {
    return r as StatsRow;
  }

  private typeLabel(key: string): string {
    return (L.caseType as Record<string, string>)[key] ?? key;
  }
}
