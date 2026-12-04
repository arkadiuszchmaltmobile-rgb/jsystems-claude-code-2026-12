import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { App } from './app';
import { testConfig } from './testing/fixtures';

describe('App', () => {
  it('renders the top bar with navigation and the business date from config', async () => {
    TestBed.configureTestingModule({
      imports: [App],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    const fixture = TestBed.createComponent(App);
    fixture.detectChanges();
    TestBed.inject(HttpTestingController).expectOne('/api/config').flush(testConfig());
    await fixture.whenStable();
    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('Nowa sprawa');
    expect(text).toContain('Sprawy');
    expect(text).toContain('Analityka');
    expect(text).toContain('Statystyki decyzji');
    expect(text).toContain('Data systemu: 2026-07-01');
  });
});
