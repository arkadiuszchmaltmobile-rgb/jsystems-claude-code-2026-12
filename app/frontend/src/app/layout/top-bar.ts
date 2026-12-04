import { Component, inject } from '@angular/core';
import { RouterLink, RouterLinkActive } from '@angular/router';
import { ConfigService } from '../core/api/config.service';
import { L } from '../core/i18n/labels';

@Component({
  selector: 'app-top-bar',
  imports: [RouterLink, RouterLinkActive],
  template: `
    <header class="top-bar">
      <a routerLink="/sprawy/nowa" class="top-bar__brand">
        <span class="top-bar__logo-box">
          <img src="logo.svg" alt="JSystems" width="115" height="36" />
        </span>
        <span>{{ L.appName }}</span>
      </a>
      <nav class="top-bar__nav" [attr.aria-label]="L.nav.mainNav">
        <a routerLink="/sprawy/nowa" routerLinkActive="active" ariaCurrentWhenActive="page">{{
          L.nav.newCase
        }}</a>
        <a
          routerLink="/sprawy"
          routerLinkActive="active"
          [routerLinkActiveOptions]="{ exact: true }"
          ariaCurrentWhenActive="page"
          >{{ L.nav.cases }}</a
        >
        <a routerLink="/analityka" routerLinkActive="active" ariaCurrentWhenActive="page">{{
          L.nav.analytics
        }}</a>
        <a routerLink="/statystyki" routerLinkActive="active" ariaCurrentWhenActive="page">{{
          L.nav.stats
        }}</a>
      </nav>
      @if (config.config(); as cfg) {
        <span class="top-bar__date">{{ L.nav.systemDate }}: {{ cfg.businessDate }}</span>
      }
    </header>
  `,
})
export class TopBar {
  protected readonly L = L;
  protected readonly config = inject(ConfigService);

  constructor() {
    this.config.load().subscribe({ error: () => undefined });
  }
}
