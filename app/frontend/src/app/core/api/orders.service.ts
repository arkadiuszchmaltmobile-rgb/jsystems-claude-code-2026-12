import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { OrderSummary } from './models';

@Injectable({ providedIn: 'root' })
export class OrdersService {
  private readonly http = inject(HttpClient);

  get(orderId: number) {
    return this.http.get<OrderSummary>(`/api/orders/${orderId}`);
  }
}
