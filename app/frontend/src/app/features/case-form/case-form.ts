import { HttpErrorResponse } from '@angular/common/http';
import { ChangeDetectorRef, Component, DestroyRef, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import {
  AbstractControl,
  FormControl,
  FormGroup,
  ReactiveFormsModule,
  ValidationErrors,
  Validators,
} from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatButtonToggleModule } from '@angular/material/button-toggle';
import { MatDatepickerModule } from '@angular/material/datepicker';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatSelectModule } from '@angular/material/select';
import { MatSnackBar, MatSnackBarModule } from '@angular/material/snack-bar';
import { Router } from '@angular/router';
import { format, isValid, parseISO } from 'date-fns';
import { map } from 'rxjs';
import { CasesService } from '../../core/api/cases.service';
import { ConfigService } from '../../core/api/config.service';
import { CaseFormValue, CaseType, OrderItem, OrderSummary } from '../../core/api/models';
import { OrdersService } from '../../core/api/orders.service';
import { problemMessage, problemOf } from '../../core/api/problem';
import { L } from '../../core/i18n/labels';
import {
  CaseProgressService,
  StepStates,
  applyProgress,
  initialSteps,
} from '../../core/progress/case-progress.service';
import { ProgressSteps } from '../../shared/progress-steps';
import { ImageDropZone, validateImage } from './image-drop-zone';

const MAX_DESCRIPTION = 2000;

function notBlank(control: AbstractControl<string | null>): ValidationErrors | null {
  return control.value && control.value.trim() ? null : { required: true };
}

function toIsoDate(date: Date | null): string {
  return date && isValid(date) ? format(date, 'yyyy-MM-dd') : '';
}

export interface FormWarnings {
  category: string | null;
  model: string | null;
  purchaseDate: string | null;
}

@Component({
  selector: 'app-case-form',
  imports: [
    ReactiveFormsModule,
    MatButtonModule,
    MatButtonToggleModule,
    MatDatepickerModule,
    MatFormFieldModule,
    MatIconModule,
    MatInputModule,
    MatProgressBarModule,
    MatSelectModule,
    MatSnackBarModule,
    ImageDropZone,
    ProgressSteps,
  ],
  templateUrl: './case-form.html',
  styleUrl: './case-form.scss',
})
export class CaseForm {
  private readonly configService = inject(ConfigService);
  private readonly orders = inject(OrdersService);
  private readonly cases = inject(CasesService);
  private readonly progress = inject(CaseProgressService);
  private readonly router = inject(Router);
  private readonly snackBar = inject(MatSnackBar);
  private readonly cdr = inject(ChangeDetectorRef);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly L = L;
  protected readonly maxDescription = MAX_DESCRIPTION;
  protected readonly config = this.configService.config;

  readonly form = new FormGroup({
    type: new FormControl<CaseType>('COMPLAINT', { nonNullable: true, validators: Validators.required }),
    orderId: new FormControl('', { nonNullable: true, validators: Validators.pattern(/^\s*\d*\s*$/) }),
    productId: new FormControl<number | null>(null),
    category: new FormControl<string | null>(null, Validators.required),
    model: new FormControl('', { nonNullable: true, validators: notBlank }),
    purchaseDate: new FormControl<Date | null>(null, [
      Validators.required,
      (c: AbstractControl<Date | null>) => this.notAfterBusinessDate(c),
    ]),
    reasonCategory: new FormControl<string | null>(null, Validators.required),
    description: new FormControl('', {
      nonNullable: true,
      validators: [
        Validators.maxLength(MAX_DESCRIPTION),
        (c: AbstractControl<string>) => this.descriptionRequiredForComplaint(c),
      ],
    }),
    image: new FormControl<File | null>(null, Validators.required),
  });

  private readonly value = toSignal(this.form.valueChanges.pipe(map(() => this.form.getRawValue())), {
    initialValue: this.form.getRawValue(),
  });

  protected readonly order = signal<OrderSummary | null>(null);
  protected readonly orderMessage = signal<string | null>(null);
  protected readonly orderLoading = signal(false);
  protected readonly imageError = signal<string | null>(null);
  protected readonly submitted = signal(false);
  protected readonly processing = signal(false);
  protected readonly steps = signal<StepStates>(initialSteps());
  private loadedOrderId: string | null = null;

  protected readonly maxDate = computed(() => {
    const cfg = this.config();
    return cfg ? parseISO(cfg.businessDate) : null;
  });

  readonly reasonOptions = computed(() => {
    const cfg = this.config();
    return cfg ? cfg.reasonCategories[this.value().type] : [];
  });

  protected readonly multiItem = computed(() => (this.order()?.items.length ?? 0) > 1);

  protected readonly selectedItem = computed<OrderItem | null>(() => {
    const order = this.order();
    if (!order) return null;
    if (order.items.length === 1) return order.items[0];
    return order.items.find((i) => i.productId === this.value().productId) ?? null;
  });

  protected readonly warnings = computed<FormWarnings>(() => {
    const order = this.order();
    const item = this.selectedItem();
    const v = this.value();
    const none: FormWarnings = { category: null, model: null, purchaseDate: null };
    if (!order) return none;
    const enteredDate = toIsoDate(v.purchaseDate);
    return {
      category:
        item && v.category && v.category !== item.category
          ? `${L.form.warn.category}: ${this.categoryLabel(item.category)}`
          : null,
      model:
        item && v.model.trim() && v.model.trim().toLowerCase() !== item.name.trim().toLowerCase()
          ? `${L.form.warn.model}: ${item.name}`
          : null,
      purchaseDate:
        enteredDate && enteredDate !== order.orderDate
          ? `${L.form.warn.purchaseDate}: ${order.orderDate}`
          : null,
    };
  });

  protected readonly descriptionLength = computed(() => this.value().description.length);

  constructor() {
    // The description validator reads the sibling `type`, which exists only after the group is built.
    this.form.controls.description.updateValueAndValidity();
    this.configService.load().subscribe({
      next: () => this.form.controls.purchaseDate.updateValueAndValidity(),
      error: (e: unknown) => this.snackBar.open(problemMessage(e, L.errors.generic), 'OK'),
    });
    this.form.controls.type.valueChanges.pipe(takeUntilDestroyed()).subscribe((type) => {
      const cfg = this.config();
      const reason = this.form.controls.reasonCategory.value;
      if (cfg && reason && !cfg.reasonCategories[type].some((o) => o.value === reason)) {
        this.form.controls.reasonCategory.setValue(null);
      }
      this.form.controls.description.updateValueAndValidity();
    });
  }

  protected categoryLabel(value: string): string {
    return this.config()?.categories.find((c) => c.value === value)?.label ?? value;
  }

  private notAfterBusinessDate(control: AbstractControl<Date | null>): ValidationErrors | null {
    const max = this.maxDate?.();
    const value = control.value;
    return max && value && isValid(value) && value.getTime() > max.getTime() ? { future: true } : null;
  }

  private descriptionRequiredForComplaint(control: AbstractControl<string>): ValidationErrors | null {
    const type = control.parent?.get('type')?.value as CaseType | undefined;
    return type === 'COMPLAINT' && !control.value?.trim() ? { requiredForComplaint: true } : null;
  }

  protected onOrderBlur(): void {
    const raw = this.form.controls.orderId.value.trim();
    if (raw === this.loadedOrderId) return;
    this.loadedOrderId = raw;
    this.order.set(null);
    this.orderMessage.set(null);
    this.setProductRequired(false);
    if (!raw || !/^\d+$/.test(raw)) return;

    this.orderLoading.set(true);
    this.orders
      .get(Number(raw))
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (order) => {
          this.orderLoading.set(false);
          this.order.set(order);
          this.applyOrder(order);
        },
        error: (err: unknown) => {
          this.orderLoading.set(false);
          const notFound = err instanceof HttpErrorResponse && err.status === 404;
          this.orderMessage.set(
            notFound ? L.errors.orderNotFound : problemMessage(err, L.errors.orderLookupFailed),
          );
        },
      });
  }

  private applyOrder(order: OrderSummary): void {
    const c = this.form.controls;
    if (!c.purchaseDate.value) c.purchaseDate.setValue(parseISO(order.orderDate));
    if (order.items.length === 1) {
      const item = order.items[0];
      c.productId.setValue(item.productId);
      if (!c.category.value) c.category.setValue(item.category);
      if (!c.model.value.trim()) c.model.setValue(item.name);
    } else {
      c.productId.setValue(null);
      this.setProductRequired(true);
    }
  }

  private setProductRequired(required: boolean): void {
    const c = this.form.controls.productId;
    c.setValidators(required ? Validators.required : null);
    if (!required) c.setValue(null);
    c.updateValueAndValidity();
  }

  protected onProductChosen(productId: number): void {
    const item = this.order()?.items.find((i) => i.productId === productId);
    if (!item) return;
    this.form.controls.category.setValue(item.category);
    this.form.controls.model.setValue(item.name);
  }

  onImage(file: File): void {
    const error = validateImage(file, this.config()?.maxImageMb ?? 10);
    this.imageError.set(error);
    this.form.controls.image.setValue(error ? null : file);
  }

  onImageRemoved(): void {
    this.imageError.set(null);
    this.form.controls.image.setValue(null);
  }

  protected readonly imageMessage = computed(() => {
    const explicit = this.imageError();
    if (explicit) return explicit;
    return this.submitted() && !this.value().image ? L.errors.imageRequired : null;
  });

  protected onSubmit(): void {
    if (this.processing()) return;
    this.submitted.set(true);
    this.form.markAllAsTouched();
    if (this.form.invalid) return;

    const v = this.form.getRawValue();
    const orderDigits = v.orderId.trim();
    const payload: CaseFormValue = {
      type: v.type,
      orderId: orderDigits ? Number(orderDigits) : undefined,
      productId: this.selectedItem()?.productId,
      category: v.category ?? '',
      model: v.model.trim(),
      purchaseDate: toIsoDate(v.purchaseDate),
      reasonCategory: v.reasonCategory ?? '',
      description: v.description,
    };

    this.processing.set(true);
    this.steps.set(initialSteps());
    this.form.disable({ emitEvent: false });

    this.cases
      .create(payload, v.image!)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: ({ caseId }) => this.followProgress(caseId),
        error: (err: unknown) => this.onSubmitError(err),
      });
  }

  private followProgress(caseId: string): void {
    this.progress
      .watch(caseId)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (event) => {
          this.steps.update((s) => applyProgress(s, event));
          if (event.type === 'done' || event.type === 'failed') {
            void this.router.navigate(['/sprawy', caseId]);
          }
        },
        error: () => void this.router.navigate(['/sprawy', caseId]),
      });
  }

  private onSubmitError(err: unknown): void {
    this.processing.set(false);
    this.form.enable({ emitEvent: false });
    const problem = problemOf(err);
    let mapped = false;
    for (const fieldError of problem?.errors ?? []) {
      if (fieldError.field === 'image') {
        this.imageError.set(fieldError.message);
        mapped = true;
        continue;
      }
      const control = this.form.get(fieldError.field);
      if (control) {
        control.setErrors({ server: fieldError.message });
        control.markAsTouched();
        mapped = true;
      }
    }
    if (!mapped) {
      this.snackBar.open(problemMessage(err, L.errors.generic), 'OK', { duration: 8000 });
    }
    this.cdr.markForCheck();
  }

  protected serverError(name: keyof typeof this.form.controls): string | null {
    const err = this.form.controls[name].errors?.['server'];
    return typeof err === 'string' ? err : null;
  }
}
