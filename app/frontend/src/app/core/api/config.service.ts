import { HttpClient } from '@angular/common/http';
import { Injectable, inject, signal } from '@angular/core';
import { Observable, shareReplay, tap } from 'rxjs';
import { AppConfig } from './models';

/** Loads `/api/config` once and exposes it as a signal. */
@Injectable({ providedIn: 'root' })
export class ConfigService {
  private readonly http = inject(HttpClient);
  private readonly state = signal<AppConfig | null>(null);
  private request$?: Observable<AppConfig>;

  readonly config = this.state.asReadonly();

  load(): Observable<AppConfig> {
    this.request$ ??= this.http.get<AppConfig>('/api/config').pipe(
      tap((cfg) => this.state.set(cfg)),
      shareReplay(1),
    );
    return this.request$;
  }
}
