import { BreakpointObserver } from '@angular/cdk/layout';
import { NgTemplateOutlet } from '@angular/common';
import {
  Component,
  DestroyRef,
  ElementRef,
  afterRenderEffect,
  computed,
  effect,
  inject,
  input,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatExpansionModule } from '@angular/material/expansion';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatSnackBar, MatSnackBarModule } from '@angular/material/snack-bar';
import { Chat } from '@ai-sdk/angular';
import { MARKED_OPTIONS, provideMarkdown } from 'ngx-markdown';
import { Observable, Subscription, map } from 'rxjs';
import { CasesService } from '../../core/api/cases.service';
import { CaseDetail, CaseMessage } from '../../core/api/models';
import { problemMessage } from '../../core/api/problem';
import { CaseChatFactory } from '../../core/chat/case-chat.factory';
import { L } from '../../core/i18n/labels';
import {
  CaseProgressService,
  PIPELINE_STEPS,
  StepStates,
  applyProgress,
  initialSteps,
} from '../../core/progress/case-progress.service';
import { MessageBubble, messageText } from '../../shared/message-bubble';
import { StatusBadge } from '../../shared/status-badge';
import { ActionBar, ManualDecision } from './action-bar';
import { DecisionPanel } from './decision-panel';

@Component({
  selector: 'app-case-detail',
  providers: [provideMarkdown({ markedOptions: { provide: MARKED_OPTIONS, useValue: { gfm: true, breaks: true } } })],
  imports: [
    ActionBar,
    DecisionPanel,
    FormsModule,
    MatButtonModule,
    MatExpansionModule,
    MatFormFieldModule,
    MatIconModule,
    MatInputModule,
    MatProgressBarModule,
    MatSnackBarModule,
    MessageBubble,
    NgTemplateOutlet,
    StatusBadge,
  ],
  templateUrl: './case-detail.html',
  styleUrl: './case-detail.scss',
})
export class CaseDetailPage {
  private readonly cases = inject(CasesService);
  private readonly progressService = inject(CaseProgressService);
  private readonly chatFactory = inject(CaseChatFactory);
  private readonly snackBar = inject(MatSnackBar);
  private readonly destroyRef = inject(DestroyRef);

  /** Route parameter `:id`. */
  readonly id = input.required<string>();

  protected readonly L = L;
  protected readonly messageText = messageText;
  protected readonly detail = signal<CaseDetail | null>(null);
  protected readonly loadError = signal<string | null>(null);
  protected readonly chat = signal<Chat<CaseMessage> | null>(null);
  protected readonly progress = signal<StepStates | null>(null);
  protected readonly busy = signal(false);
  protected readonly draft = signal('');
  private lastSent = '';
  private progressSub?: Subscription;

  protected readonly narrow = toSignal(
    inject(BreakpointObserver)
      .observe('(max-width: 1023.98px)')
      .pipe(map((s) => s.matches)),
    { initialValue: false },
  );

  protected readonly streaming = computed(() => {
    const status = this.chat()?.status;
    return status === 'submitted' || status === 'streaming';
  });

  protected readonly pipelineRunning = computed(() => this.progress() !== null);

  protected readonly canReevaluate = computed(
    () => !!this.detail()?.actions.canReevaluate && !this.streaming() && !this.pipelineRunning(),
  );

  protected readonly canSend = computed(
    () => !!this.draft().trim() && !this.streaming() && !this.pipelineRunning(),
  );

  private readonly messageLog = viewChild<ElementRef<HTMLElement>>('messageLog');

  constructor() {
    this.destroyRef.onDestroy(() => void this.chat()?.stop());
    // Keep the newest message in view while a reply streams in.
    afterRenderEffect(() => {
      const messages = this.chat()?.messages ?? [];
      const last = messages[messages.length - 1];
      const length = last ? messageText(last).length : 0;
      const el = this.messageLog()?.nativeElement;
      if (el && length >= 0) {
        el.scrollTop = el.scrollHeight;
      }
    });
    effect(() => {
      const id = this.id();
      untracked(() => this.load(id, true));
    });
  }

  private caseId(): string {
    return this.id();
  }

  private load(id: string, resetChat: boolean): void {
    this.cases
      .get(id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (detail) => {
          this.detail.set(detail);
          this.loadError.set(null);
          const existing = this.chat();
          if (resetChat || !existing) {
            existing?.stop();
            this.chat.set(this.chatFactory.create(id, detail.messages, (e) => this.onChatError(e)));
          } else {
            existing.messages = detail.messages;
          }
          if (detail.status === 'PROCESSING' && !this.progressSub) {
            this.follow(this.progressFrom(detail));
          }
        },
        error: (e: unknown) => this.loadError.set(problemMessage(e, L.errors.caseLoad)),
      });
  }

  private progressFrom(detail: CaseDetail): StepStates {
    const steps = initialSteps();
    for (const s of detail.latestEvaluation?.steps ?? []) {
      if (PIPELINE_STEPS.includes(s.name)) steps[s.name] = s.state;
    }
    return steps;
  }

  /** Follows `/events` until done/failed, then re-fetches the case and replaces chat messages. */
  private follow(start: StepStates = initialSteps()): void {
    const id = this.caseId();
    this.progress.set(start);
    this.progressSub = this.progressService
      .watch(id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (event) => this.progress.update((s) => (s ? applyProgress(s, event) : s)),
        complete: () => this.finishProgress(id),
        error: () => this.finishProgress(id),
      });
  }

  private finishProgress(id: string): void {
    this.progressSub = undefined;
    this.progress.set(null);
    this.load(id, false);
  }

  protected send(): void {
    const chat = this.chat();
    const text = this.draft().trim();
    if (!chat || !this.canSend()) return;
    this.lastSent = this.draft();
    this.draft.set('');
    void chat.sendMessage({ text });
  }

  protected onEnter(event: Event): void {
    const e = event as KeyboardEvent;
    if (e.shiftKey || e.isComposing) return;
    e.preventDefault();
    this.send();
  }

  protected stop(): void {
    void this.chat()?.stop();
  }

  private onChatError(error: Error): void {
    if (!this.draft()) this.draft.set(this.lastSent);
    this.snackBar.open(error.message && !error.message.startsWith('{') ? error.message : L.errors.chat, 'OK', {
      duration: 8000,
    });
  }

  protected reevaluate(): void {
    this.runPipeline(this.cases.reevaluate(this.caseId()));
  }

  protected retry(): void {
    this.runPipeline(this.cases.retry(this.caseId()));
  }

  private runPipeline(request: Observable<unknown>): void {
    this.busy.set(true);
    request.pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: () => {
        this.busy.set(false);
        this.follow();
      },
      error: (e: unknown) => this.fail(e),
    });
  }

  protected confirm(): void {
    this.submitDecision({ action: 'CONFIRM' });
  }

  protected decide(d: ManualDecision): void {
    this.submitDecision({ action: 'DECIDE', decision: d.decision, comment: d.comment });
  }

  private submitDecision(body: Parameters<CasesService['decide']>[1]): void {
    this.busy.set(true);
    this.cases
      .decide(this.caseId(), body)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (detail) => {
          this.busy.set(false);
          this.detail.set(detail);
        },
        error: (e: unknown) => this.fail(e),
      });
  }

  private fail(e: unknown): void {
    this.busy.set(false);
    this.snackBar.open(problemMessage(e, L.errors.generic), 'OK', { duration: 8000 });
  }
}
