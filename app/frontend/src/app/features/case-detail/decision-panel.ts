import { PercentPipe } from '@angular/common';
import { Component, computed, input } from '@angular/core';
import { MatExpansionModule } from '@angular/material/expansion';
import { MatIconModule } from '@angular/material/icon';
import { MatTableModule } from '@angular/material/table';
import {
  CaseDetail,
  CaseStatus,
  ImageDescription,
  Judgment,
  PipelineStep,
  RuleResult,
} from '../../core/api/models';
import { L } from '../../core/i18n/labels';
import { StepStates } from '../../core/progress/case-progress.service';
import { ProgressSteps } from '../../shared/progress-steps';

type ImageField = keyof typeof L.detail.imageFields;

/** Read-only panel: Reguły, Jev, Trasowanie, Ostrzeżenia, Opis zdjęcia (PRD 9.2, AC-36..38). */
@Component({
  selector: 'app-decision-panel',
  imports: [MatExpansionModule, MatIconModule, MatTableModule, PercentPipe, ProgressSteps],
  templateUrl: './decision-panel.html',
  styles: `
    :host { display: flex; flex-direction: column; gap: 20px; min-width: 0; }
    .table-scroll { overflow-x: auto; max-width: 100%; }
    .data-table { width: 100%; }
    td { overflow-wrap: break-word; }
    section h2 { margin-bottom: 8px; }
    .placeholder { color: #666; font-style: italic; }
    .triggers { display: flex; flex-wrap: wrap; gap: 6px; margin-top: 6px; }
    .thumb { width: 100%; max-height: 220px; object-fit: contain; border-radius: 12px; background: #f5f5f5; }
    dl { display: grid; grid-template-columns: auto 1fr; gap: 4px 12px; margin: 8px 0 0; font-size: 14px; }
    dt { font-weight: 600; }
    dd { margin: 0; }
    td, th { padding: 4px 6px !important; font-size: 13px; }
  `,
})
export class DecisionPanel {
  readonly detail = input.required<CaseDetail>();
  /** Live step states while a pipeline run is in progress, otherwise null. */
  readonly progress = input<StepStates | null>(null);

  protected readonly L = L;
  protected readonly ruleColumns = ['id', 'name', 'outcome', 'value'];
  protected readonly jevColumns = ['label', 'value', 'probability', 'threshold'];

  protected readonly evaluation = computed(() => this.detail().latestEvaluation);
  protected readonly rules = computed<RuleResult[]>(() => this.evaluation()?.rules ?? []);
  protected readonly jev = computed<Judgment[]>(() => this.evaluation()?.jev ?? []);

  protected readonly imageFields = computed(() => {
    const desc = this.evaluation()?.imageDescription;
    if (!desc) return [];
    return (Object.keys(L.detail.imageFields) as ImageField[])
      .filter((k) => desc[k as keyof ImageDescription] !== null && desc[k as keyof ImageDescription] !== undefined)
      .map((k) => ({ label: L.detail.imageFields[k], value: this.format(desc[k as keyof ImageDescription]) }));
  });

  /** Placeholder text for a section whose data is missing. */
  protected stepPlaceholder(step: PipelineStep): string {
    const live = this.progress()?.[step];
    if (live && live !== 'DONE' && live !== 'FAILED' && live !== 'SKIPPED') return L.detail.pending;
    const state = this.evaluation()?.steps.find((s) => s.name === step)?.state;
    return state === 'RUNNING' || state === 'PENDING' ? L.detail.pending : L.detail.noData;
  }

  protected routingLabel(outcome: string): string {
    return (L.status as Record<string, string>)[outcome as CaseStatus] ?? outcome;
  }

  protected rule(row: unknown): RuleResult {
    return row as RuleResult;
  }

  protected judgment(row: unknown): Judgment {
    return row as Judgment;
  }

  protected warningLabel(field: 'category' | 'model' | 'purchaseDate'): string {
    return L.form[field === 'category' ? 'category' : field === 'model' ? 'model' : 'purchaseDate'];
  }

  private format(value: unknown): string {
    if (value === true) return L.detail.yes;
    if (value === false) return L.detail.no;
    return String(value);
  }
}
