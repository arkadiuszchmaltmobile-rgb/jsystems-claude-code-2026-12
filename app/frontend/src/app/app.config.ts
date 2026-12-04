import { registerLocaleData } from '@angular/common';
import { provideHttpClient, withFetch } from '@angular/common/http';
import localePl from '@angular/common/locales/pl';
import {
  ApplicationConfig,
  LOCALE_ID,
  inject,
  provideAppInitializer,
  provideBrowserGlobalErrorListeners,
} from '@angular/core';
import { MAT_DATE_LOCALE } from '@angular/material/core';
import { provideDateFnsAdapter } from '@angular/material-date-fns-adapter';
import { MatIconRegistry } from '@angular/material/icon';
import { provideRouter, withComponentInputBinding } from '@angular/router';
import { pl } from 'date-fns/locale';
import { routes } from './app.routes';

registerLocaleData(localePl);

export const PL_DATE_FORMATS = {
  parse: { dateInput: ['dd.MM.yyyy', 'd.M.yyyy', 'yyyy-MM-dd'] },
  display: {
    dateInput: 'dd.MM.yyyy',
    monthYearLabel: 'LLL yyyy',
    dateA11yLabel: 'd MMMM yyyy',
    monthYearA11yLabel: 'LLLL yyyy',
  },
};

/** Locale and date providers shared by the app and component tests. */
export const localeProviders = [
  { provide: LOCALE_ID, useValue: 'pl' },
  { provide: MAT_DATE_LOCALE, useValue: pl },
  provideDateFnsAdapter(PL_DATE_FORMATS),
];

export const appConfig: ApplicationConfig = {
  providers: [
    provideBrowserGlobalErrorListeners(),
    provideRouter(routes, withComponentInputBinding()),
    provideHttpClient(withFetch()),
    ...localeProviders,
    provideAppInitializer(() => {
      inject(MatIconRegistry).setDefaultFontSetClass('material-symbols-outlined');
    }),
  ],
};
