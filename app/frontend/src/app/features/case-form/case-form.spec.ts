import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { localeProviders } from '../../app.config';
import { EVENT_SOURCE_FACTORY } from '../../core/progress/case-progress.service';
import {
  FakeEventSource,
  multiItemOrder,
  singleItemOrder,
  testConfig,
} from '../../testing/fixtures';
import { CaseForm } from './case-form';

function file(name: string, type: string, size = 1000): File {
  const f = new File([new Uint8Array(10)], name, { type });
  Object.defineProperty(f, 'size', { value: size });
  return f;
}

describe('CaseForm', () => {
  let http: HttpTestingController;
  let router: Router;

  async function setup() {
    TestBed.configureTestingModule({
      imports: [CaseForm],
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        ...localeProviders,
        { provide: EVENT_SOURCE_FACTORY, useValue: FakeEventSource.factory },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    router = TestBed.inject(Router);
    vi.spyOn(router, 'navigate').mockResolvedValue(true);
    const fixture = TestBed.createComponent(CaseForm);
    fixture.detectChanges();
    http.expectOne('/api/config').flush(testConfig());
    await fixture.whenStable();
    const cmp = fixture.componentInstance;
    const el = fixture.nativeElement as HTMLElement;
    const text = () => el.textContent ?? '';
    const submit = async () => {
      el.querySelector('form')!.dispatchEvent(new Event('submit'));
      await fixture.whenStable();
    };
    const fillValid = () => {
      cmp.form.patchValue({
        type: 'COMPLAINT',
        category: 'laptop',
        model: 'Nexon X15',
        purchaseDate: new Date(2025, 10, 3),
        reasonCategory: 'battery issue',
        description: 'Bateria spada do 50%',
      });
      cmp.onImage(file('a.jpg', 'image/jpeg'));
    };
    const blurOrder = async (value: string) => {
      const input = el.querySelector<HTMLInputElement>('input[formControlName=orderId]')!;
      input.value = value;
      input.dispatchEvent(new Event('input'));
      input.dispatchEvent(new Event('blur'));
      await fixture.whenStable();
    };
    return { fixture, cmp, el, text, submit, fillValid, blurOrder };
  }

  afterEach(() => {
    http.verify();
    FakeEventSource.instances = [];
  });

  it('clears a complaint reason when switching to Zwrot and lists the 3 return reasons', async () => {
    const { cmp, fixture } = await setup();
    cmp.form.controls.reasonCategory.setValue('battery issue');
    cmp.form.controls.type.setValue('RETURN');
    await fixture.whenStable();
    expect(cmp.form.controls.reasonCategory.value).toBeNull();
    expect(cmp.reasonOptions().map((o) => o.value)).toEqual([
      'changed mind',
      'does not meet expectations',
      'wrong item delivered',
    ]);
  });

  it('requires a description for complaints (whitespace only) and sends nothing', async () => {
    const { cmp, submit, text, fillValid } = await setup();
    fillValid();
    cmp.form.controls.description.setValue('   ');
    await submit();
    expect(text()).toContain('Opis jest wymagany dla reklamacji');
    http.expectNone('/api/cases');
  });

  it('allows a return with an empty description', async () => {
    const { cmp, submit, fillValid } = await setup();
    fillValid();
    cmp.form.patchValue({ type: 'RETURN', reasonCategory: 'changed mind', description: '' });
    await submit();
    const req = http.expectOne('/api/cases');
    expect(req.request.body instanceof FormData).toBe(true);
    req.flush({ caseId: '5', number: 'SPR-0005' }, { status: 202, statusText: 'Accepted' });
  });

  it('shows "Dodaj zdjęcie urządzenia" without an image', async () => {
    const { cmp, submit, text, fillValid } = await setup();
    fillValid();
    cmp.onImageRemoved();
    await submit();
    expect(text()).toContain('Dodaj zdjęcie urządzenia');
    http.expectNone('/api/cases');
  });

  it('rejects a GIF and a PNG over 10 MB with the PRD messages', async () => {
    const { cmp, fixture, text } = await setup();
    cmp.onImage(file('a.gif', 'image/gif'));
    await fixture.whenStable();
    expect(text()).toContain('Dozwolone formaty: JPG, PNG, WebP');
    expect(cmp.form.controls.image.value).toBeNull();

    cmp.onImage(file('b.png', 'image/png', 10.1 * 1024 * 1024));
    await fixture.whenStable();
    expect(text()).toContain('Plik przekracza limit 10 MB');
    expect(cmp.form.controls.image.value).toBeNull();
  });

  it('rejects a purchase date after the business date', async () => {
    const { cmp, submit, text, fillValid } = await setup();
    fillValid();
    cmp.form.controls.purchaseDate.setValue(new Date(2026, 6, 2));
    await submit();
    expect(text()).toContain('Data zakupu nie może być późniejsza niż data bieżąca systemu');
    http.expectNone('/api/cases');
  });

  it('treats a typed 31.02.2026 as an invalid date', async () => {
    const { el, cmp, fixture } = await setup();
    const input = el.querySelector<HTMLInputElement>('input[formControlName=purchaseDate]')!;
    input.value = '31.02.2026';
    input.dispatchEvent(new Event('input'));
    await fixture.whenStable();
    expect(cmp.form.controls.purchaseDate.valid).toBe(false);
  });

  it('prefills empty fields from a single-item order and shows the summary', async () => {
    const { cmp, blurOrder, text, fixture } = await setup();
    await blurOrder('1001');
    http.expectOne('/api/orders/1001').flush(singleItemOrder());
    await fixture.whenStable();
    expect(cmp.form.controls.category.value).toBe('laptop');
    expect(cmp.form.controls.model.value).toBe('Nexon X15');
    expect(cmp.form.controls.purchaseDate.value?.getFullYear()).toBe(2025);
    expect(text()).toContain('Jan Testowy');
  });

  it('requires the product picker for a multi-item order', async () => {
    const { cmp, blurOrder, submit, text, fillValid, fixture } = await setup();
    fillValid();
    await blurOrder('1002');
    http.expectOne('/api/orders/1002').flush(multiItemOrder());
    await fixture.whenStable();
    expect(text()).toContain('Produkt z zamówienia');
    await submit();
    expect(text()).toContain('Wybierz produkt z zamówienia');
    http.expectNone('/api/cases');
  });

  it('warns when the model differs from the order, ignoring case and whitespace', async () => {
    const { cmp, blurOrder, text, fixture } = await setup();
    cmp.form.controls.model.setValue('Other Model');
    cmp.form.controls.purchaseDate.setValue(new Date(2025, 11, 1));
    await blurOrder('1001');
    http.expectOne('/api/orders/1001').flush(singleItemOrder());
    await fixture.whenStable();
    expect(text()).toContain('Model w zamówieniu: Nexon X15');
    expect(text()).toContain('Data zakupu w zamówieniu: 2025-11-03');

    cmp.form.controls.model.setValue('  nexon x15 ');
    await fixture.whenStable();
    expect(text()).not.toContain('Model w zamówieniu');
  });

  it('shows "Nie znaleziono zamówienia o tym numerze" for 404', async () => {
    const { blurOrder, text, fixture } = await setup();
    await blurOrder('999');
    http
      .expectOne('/api/orders/999')
      .flush(
        { detail: 'Nie znaleziono zamówienia o tym numerze' },
        { status: 404, statusText: 'Not Found' },
      );
    await fixture.whenStable();
    expect(text()).toContain('Nie znaleziono zamówienia o tym numerze');
  });

  it('disables the form, advances the step list and navigates on done', async () => {
    const { cmp, submit, fillValid, el, fixture } = await setup();
    fillValid();
    await submit();
    http.expectOne('/api/cases').flush({ caseId: '5', number: 'SPR-0005' }, { status: 202, statusText: 'Accepted' });
    await fixture.whenStable();
    expect(cmp.form.disabled).toBe(true);
    expect(el.querySelector<HTMLButtonElement>('button[type=submit]')!.disabled).toBe(true);

    const es = FakeEventSource.latest();
    expect(es.url).toBe('/api/cases/5/events');
    es.emit('step', { step: 'IMAGE', state: 'DONE' });
    es.emit('step', { step: 'RULES', state: 'RUNNING' });
    await fixture.whenStable();
    expect(el.querySelector('[aria-current=step]')?.textContent).toContain('Reguły');
    es.emit('step', { step: 'RULES', state: 'DONE' });
    es.emit('step', { step: 'JEV', state: 'DONE' });
    es.emit('step', { step: 'PROPOSAL', state: 'DONE' });
    es.emit('done', { status: 'READY_FOR_CONFIRMATION' });
    await fixture.whenStable();
    expect(es.closed).toBe(true);
    expect(router.navigate).toHaveBeenCalledWith(['/sprawy', '5']);
  });

  it('navigates to the case on a failed step as well', async () => {
    const { submit, fillValid, fixture } = await setup();
    fillValid();
    await submit();
    http.expectOne('/api/cases').flush({ caseId: '6', number: 'SPR-0006' }, { status: 202, statusText: 'Accepted' });
    await fixture.whenStable();
    FakeEventSource.latest().emit('failed', { step: 'JEV', message: 'timeout' });
    await fixture.whenStable();
    expect(router.navigate).toHaveBeenCalledWith(['/sprawy', '6']);
  });

  it('maps server field errors onto controls', async () => {
    const { submit, fillValid, text, fixture } = await setup();
    fillValid();
    await submit();
    http.expectOne('/api/cases').flush(
      { detail: 'Błąd walidacji', errors: [{ field: 'model', message: 'Model jest nieznany' }] },
      { status: 400, statusText: 'Bad Request' },
    );
    await fixture.whenStable();
    expect(text()).toContain('Model jest nieznany');
  });
});
