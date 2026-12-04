import { Component, computed, effect, input, output, signal } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { L } from '../../core/i18n/labels';

const ALLOWED_TYPES = ['image/jpeg', 'image/png', 'image/webp'];

/** Client-side image checks with the PRD messages (AC-05). Returns null when valid. */
export function validateImage(file: File, maxMb: number): string | null {
  if (!ALLOWED_TYPES.includes(file.type)) {
    return L.errors.imageFormat;
  }
  if (file.size > maxMb * 1024 * 1024) {
    return L.errors.imageSize;
  }
  return null;
}

/** Native drag-and-drop + hidden file input with thumbnail and "Usuń" (no CDK). */
@Component({
  selector: 'app-image-drop-zone',
  imports: [MatButtonModule, MatIconModule],
  template: `
    @if (file(); as f) {
      <div class="drop-zone drop-zone--filled">
        @if (previewUrl(); as url) {
          <img [src]="url" [alt]="L.form.drop.preview" class="drop-zone__thumb" />
        }
        <span class="drop-zone__name">{{ f.name }}</span>
        <button mat-button type="button" (click)="removed.emit()" [disabled]="disabled()">
          <mat-icon>delete</mat-icon>{{ L.form.drop.remove }}
        </button>
      </div>
    } @else {
      <div
        class="drop-zone"
        [class.drop-zone--over]="dragOver()"
        [class.drop-zone--invalid]="!!error()"
        (dragover)="onDragOver($event)"
        (dragleave)="dragOver.set(false)"
        (drop)="onDrop($event)"
      >
        <mat-icon aria-hidden="true">add_photo_alternate</mat-icon>
        <span>
          {{ L.form.drop.prompt }}
          <button mat-button type="button" (click)="picker.click()" [disabled]="disabled()">
            {{ L.form.drop.choose }}
          </button>
        </span>
        <span class="muted">{{ L.form.drop.formats }}</span>
      </div>
    }
    <input
      #picker
      type="file"
      hidden
      accept="image/jpeg,image/png,image/webp"
      [attr.aria-label]="L.form.image"
      (change)="onPick($event)"
    />
    @if (error(); as msg) {
      <div class="drop-zone__error" role="alert">{{ msg }}</div>
    }
  `,
  styles: `
    .drop-zone {
      display: flex; flex-direction: column; align-items: center; gap: 6px;
      border: 2px dashed #d6d6d6; border-radius: 16px; padding: 20px; text-align: center;
    }
    .drop-zone--over { border-color: #800000; background: rgba(128, 0, 0, 0.05); }
    .drop-zone--invalid { border-color: #c23b3b; }
    .drop-zone--filled { flex-direction: row; justify-content: space-between; border-style: solid; }
    .drop-zone__thumb { width: 96px; height: 72px; object-fit: cover; border-radius: 8px; }
    .drop-zone__name { flex: 1; overflow-wrap: anywhere; }
    .drop-zone__error { color: #c23b3b; font-size: 13px; margin-top: 4px; }
  `,
})
export class ImageDropZone {
  readonly file = input<File | null>(null);
  readonly error = input<string | null>(null);
  readonly disabled = input(false);
  readonly fileSelected = output<File>();
  readonly removed = output<void>();

  protected readonly L = L;
  protected readonly dragOver = signal(false);
  protected readonly previewUrl = computed(() => {
    const f = this.file();
    return f && typeof URL.createObjectURL === 'function' ? URL.createObjectURL(f) : null;
  });

  constructor() {
    effect((onCleanup) => {
      const url = this.previewUrl();
      onCleanup(() => {
        if (url) URL.revokeObjectURL(url);
      });
    });
  }

  protected onDragOver(event: DragEvent): void {
    event.preventDefault();
    if (!this.disabled()) this.dragOver.set(true);
  }

  protected onDrop(event: DragEvent): void {
    event.preventDefault();
    this.dragOver.set(false);
    const first = event.dataTransfer?.files?.[0];
    if (first && !this.disabled()) this.fileSelected.emit(first);
  }

  protected onPick(event: Event): void {
    const inputEl = event.target as HTMLInputElement;
    const first = inputEl.files?.[0];
    if (first) this.fileSelected.emit(first);
    inputEl.value = '';
  }
}
