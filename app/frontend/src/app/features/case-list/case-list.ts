import { DatePipe } from '@angular/common';
import { Component, OnInit, inject, input, signal } from '@angular/core';
import { MatSlideToggleModule } from '@angular/material/slide-toggle';
import { MatTableModule } from '@angular/material/table';
import { Router, RouterLink } from '@angular/router';
import { CasesService } from '../../core/api/cases.service';
import { CaseListItem } from '../../core/api/models';
import { problemMessage } from '../../core/api/problem';
import { L } from '../../core/i18n/labels';

@Component({
  selector: 'app-case-list',
  imports: [DatePipe, MatSlideToggleModule, MatTableModule, RouterLink],
  template: `
    <div class="list-header">
      <h1>{{ L.list.title }}</h1>
      <mat-slide-toggle [checked]="awaitingOnly()" (change)="toggle($event.checked)">
        {{ L.list.awaitingFilter }}
      </mat-slide-toggle>
    </div>

    @if (error(); as msg) {
      <p role="alert" class="warning-text">{{ msg }}</p>
    } @else if (loaded() && rows().length === 0) {
      <div class="card empty">
        <p>{{ L.list.empty }}</p>
        <a routerLink="/sprawy/nowa">{{ L.list.emptyLink }}</a>
      </div>
    } @else if (rows().length > 0) {
      <table mat-table [dataSource]="rows()" class="data-table card">
        <ng-container matColumnDef="createdAt">
          <th mat-header-cell *matHeaderCellDef>{{ L.list.date }}</th>
          <td mat-cell *matCellDef="let r">{{ r.createdAt | date: 'dd.MM.yyyy HH:mm' }}</td>
        </ng-container>
        <ng-container matColumnDef="number">
          <th mat-header-cell *matHeaderCellDef>{{ L.list.number }}</th>
          <td mat-cell *matCellDef="let r">
            <a [routerLink]="['/sprawy', r.id]">{{ r.number }}</a>
          </td>
        </ng-container>
        <ng-container matColumnDef="type">
          <th mat-header-cell *matHeaderCellDef>{{ L.list.type }}</th>
          <td mat-cell *matCellDef="let r">{{ L.caseType[typed(r).type] }}</td>
        </ng-container>
        <ng-container matColumnDef="product">
          <th mat-header-cell *matHeaderCellDef>{{ L.list.product }}</th>
          <td mat-cell *matCellDef="let r">{{ r.productName }}</td>
        </ng-container>
        <ng-container matColumnDef="proposed">
          <th mat-header-cell *matHeaderCellDef>{{ L.list.proposed }}</th>
          <td mat-cell *matCellDef="let r">{{ decision(typed(r).proposedDecision) }}</td>
        </ng-container>
        <ng-container matColumnDef="final">
          <th mat-header-cell *matHeaderCellDef>{{ L.list.final }}</th>
          <td mat-cell *matCellDef="let r">{{ decision(typed(r).finalDecision) }}</td>
        </ng-container>
        <ng-container matColumnDef="status">
          <th mat-header-cell *matHeaderCellDef>{{ L.list.status }}</th>
          <td mat-cell *matCellDef="let r">
            <span class="badge" [class]="typed(r).status === 'DECIDED' ? 'badge--decided' : 'badge--human'">
              {{ L.listStatus[typed(r).status] }}
            </span>
          </td>
        </ng-container>
        <ng-container matColumnDef="source">
          <th mat-header-cell *matHeaderCellDef>{{ L.list.source }}</th>
          <td mat-cell *matCellDef="let r">
            {{ typed(r).decisionSource ? L.source[typed(r).decisionSource!] : L.list.none }}
          </td>
        </ng-container>
        <tr mat-header-row *matHeaderRowDef="columns"></tr>
        <tr mat-row *matRowDef="let r; columns: columns" class="clickable" (click)="open(r)"></tr>
      </table>
    }
  `,
  styles: `
    .list-header { display: flex; align-items: center; justify-content: space-between; gap: 16px; flex-wrap: wrap; }
    .empty { text-align: center; padding: 40px; }
    .clickable { cursor: pointer; }
    .clickable:hover { background: #f5f5f5; }
  `,
})
export class CaseList implements OnInit {
  private readonly cases = inject(CasesService);
  private readonly router = inject(Router);

  /** Bound from the `status` query parameter (`awaiting`). */
  readonly status = input<string | undefined>();

  protected readonly L = L;
  protected readonly columns = ['createdAt', 'number', 'type', 'product', 'proposed', 'final', 'status', 'source'];
  protected readonly rows = signal<CaseListItem[]>([]);
  protected readonly loaded = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly awaitingOnly = signal(false);

  ngOnInit(): void {
    this.awaitingOnly.set(this.status() === 'awaiting');
    this.load();
  }

  protected typed(row: unknown): CaseListItem {
    return row as CaseListItem;
  }

  protected decision(value: CaseListItem['proposedDecision']): string {
    return value ? L.decision[value] : L.list.none;
  }

  protected toggle(checked: boolean): void {
    this.awaitingOnly.set(checked);
    void this.router.navigate([], { queryParams: { status: checked ? 'awaiting' : null } });
    this.load();
  }

  protected open(row: CaseListItem): void {
    void this.router.navigate(['/sprawy', row.id]);
  }

  private load(): void {
    this.cases.list(this.awaitingOnly()).subscribe({
      next: (rows) => {
        this.rows.set(rows);
        this.error.set(null);
        this.loaded.set(true);
      },
      error: (e: unknown) => this.error.set(problemMessage(e, L.errors.generic)),
    });
  }
}
