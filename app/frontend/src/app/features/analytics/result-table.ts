import { Component, computed, input } from '@angular/core';
import { MatTableModule } from '@angular/material/table';
import { AnalyticsTableData } from '../../core/api/models';
import { L } from '../../core/i18n/labels';

/** Renders a `data-table` part (dynamic columns) as a Material table. */
@Component({
  selector: 'app-result-table',
  imports: [MatTableModule],
  template: `
    <div class="table-scroll">
      <table mat-table [dataSource]="table().rows" class="data-table">
        @for (col of table().columns; track $index) {
          <ng-container [matColumnDef]="ids()[$index]">
            <th mat-header-cell *matHeaderCellDef>{{ col }}</th>
            <td mat-cell *matCellDef="let row">{{ cell(row, $index) }}</td>
          </ng-container>
        }
        <tr mat-header-row *matHeaderRowDef="ids()"></tr>
        <tr mat-row *matRowDef="let row; columns: ids()"></tr>
      </table>
    </div>
    @if (table().truncated) {
      <p class="muted">{{ L.analytics.truncated }}</p>
    }
  `,
  styles: `.table-scroll { overflow-x: auto; margin: 8px 0; }`,
})
export class ResultTable {
  readonly table = input.required<AnalyticsTableData>();
  protected readonly L = L;
  protected readonly ids = computed(() => this.table().columns.map((_, i) => `c${i}`));

  protected cell(row: unknown, index: number): string {
    const value = (row as unknown[])[index];
    return value === null || value === undefined ? '—' : String(value);
  }
}
