import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import {
  CaseDetail,
  CaseFormValue,
  CaseListItem,
  CreatedCase,
  DecisionRequest,
  OverrideStats,
} from './models';

@Injectable({ providedIn: 'root' })
export class CasesService {
  private readonly http = inject(HttpClient);

  create(value: CaseFormValue, image: File) {
    const body = new FormData();
    body.append('case', new Blob([JSON.stringify(value)], { type: 'application/json' }));
    body.append('image', image, image.name);
    return this.http.post<CreatedCase>('/api/cases', body);
  }

  list(awaitingOnly: boolean) {
    const params = awaitingOnly ? new HttpParams().set('status', 'awaiting') : undefined;
    return this.http.get<CaseListItem[]>('/api/cases', { params });
  }

  get(id: string) {
    return this.http.get<CaseDetail>(`/api/cases/${id}`);
  }

  reevaluate(id: string) {
    return this.http.post<{ caseId: string }>(`/api/cases/${id}/reevaluate`, null);
  }

  retry(id: string) {
    return this.http.post<{ caseId: string }>(`/api/cases/${id}/retry`, null);
  }

  decide(id: string, request: DecisionRequest) {
    return this.http.post<CaseDetail>(`/api/cases/${id}/decision`, request);
  }

  overrideStats(from: string, to: string) {
    const params = new HttpParams().set('from', from).set('to', to);
    return this.http.get<OverrideStats>('/api/stats/overrides', { params });
  }
}
