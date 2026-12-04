import { Routes } from '@angular/router';

export const routes: Routes = [
  { path: '', pathMatch: 'full', redirectTo: 'sprawy/nowa' },
  {
    path: 'sprawy/nowa',
    title: 'Nowa sprawa',
    loadComponent: () => import('./features/case-form/case-form').then((m) => m.CaseForm),
  },
  {
    path: 'sprawy/:id',
    title: 'Sprawa',
    loadComponent: () =>
      import('./features/case-detail/case-detail').then((m) => m.CaseDetailPage),
  },
  {
    path: 'sprawy',
    title: 'Sprawy',
    loadComponent: () => import('./features/case-list/case-list').then((m) => m.CaseList),
  },
  {
    path: 'analityka',
    title: 'Analityka',
    loadComponent: () => import('./features/analytics/analytics').then((m) => m.Analytics),
  },
  {
    path: 'statystyki',
    title: 'Statystyki decyzji',
    loadComponent: () => import('./features/stats/stats').then((m) => m.Stats),
  },
  { path: '**', redirectTo: 'sprawy/nowa' },
];
