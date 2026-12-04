// Synthetic test data mirroring the backend contract (no real customer data).
import { AppConfig, CaseDetail, Evaluation, OrderSummary } from '../core/api/models';

export function testConfig(): AppConfig {
  return {
    businessDate: '2026-07-01',
    categories: [
      { value: 'laptop', label: 'Laptop' },
      { value: 'router', label: 'Router' },
      { value: 'monitor', label: 'Monitor' },
      { value: 'smartphone', label: 'Smartfon' },
      { value: 'headphones', label: 'Słuchawki' },
      { value: 'smartwatch', label: 'Smartwatch' },
      { value: 'tablet', label: 'Tablet' },
    ],
    reasonCategories: {
      COMPLAINT: [
        { value: 'battery issue', label: 'Problem z baterią' },
        { value: 'connectivity issues', label: 'Problemy z łącznością' },
        { value: 'damaged in transport', label: 'Uszkodzenie w transporcie' },
        { value: 'manufacturing defect', label: 'Wada fabryczna' },
        { value: 'performance issues', label: 'Problemy z wydajnością' },
        { value: 'screen defect', label: 'Wada ekranu' },
      ],
      RETURN: [
        { value: 'changed mind', label: 'Zmiana decyzji' },
        { value: 'does not meet expectations', label: 'Nie spełnia oczekiwań' },
        { value: 'wrong item delivered', label: 'Dostarczono inny produkt' },
      ],
    },
    maxImageMb: 10,
    maxDescription: 2000,
  };
}

export function singleItemOrder(): OrderSummary {
  return {
    orderId: 1001,
    orderDate: '2025-11-03',
    status: 'completed',
    customer: { id: 7, name: 'Jan Testowy', country: 'PL' },
    items: [{ productId: 11, name: 'Nexon X15', category: 'laptop', quantity: 1 }],
    history: { complaints: 1, returns: 0, savedCases: 0 },
  };
}

export function multiItemOrder(): OrderSummary {
  return {
    ...singleItemOrder(),
    orderId: 1002,
    items: [
      { productId: 11, name: 'Nexon X15', category: 'laptop', quantity: 1 },
      { productId: 12, name: 'Pixelon P9 Pro', category: 'smartphone', quantity: 1 },
    ],
  };
}

export function testEvaluation(overrides: Partial<Evaluation> = {}): Evaluation {
  return {
    sequence: 1,
    steps: [
      { name: 'IMAGE', state: 'DONE' },
      { name: 'RULES', state: 'DONE' },
      { name: 'JEV', state: 'DONE' },
      { name: 'PROPOSAL', state: 'DONE' },
    ],
    failedStep: null,
    failedStepLabel: null,
    imageDescription: {
      isElectronicDevice: true,
      usable: true,
      unusableReason: null,
      damageVisible: false,
      damageType: null,
      likelyCause: null,
      userCausedLikely: false,
      signsOfUse: null,
      complete: null,
      originalPackagingVisible: null,
      resaleableAsNew: null,
      summaryPl: 'Laptop bez widocznych uszkodzeń.',
    },
    rules: [
      { id: 'OG-1', name: 'Zamówienie zrealizowane', outcome: 'PASS', value: 'completed', hard: true },
      { id: 'RK-1', name: 'Okres gwarancji', outcome: 'PASS', value: 'do 2027-11-03', hard: true },
      { id: 'RK-3', name: 'Znany problem', outcome: 'NO_DATA', value: 'brak karty produktu', hard: false },
    ],
    jev: [
      {
        name: 'knownIssueMatch',
        label: 'Dopasowanie do znanego problemu',
        value: 'yes',
        valueLabel: 'tak',
        probability: 0.93,
        threshold: 0.7,
        belowThreshold: false,
      },
      {
        name: 'userCausedDamage',
        label: 'Uszkodzenie z winy użytkownika',
        value: 'no',
        valueLabel: 'nie',
        probability: 0.55,
        threshold: 0.7,
        belowThreshold: true,
      },
    ],
    routing: { outcome: 'REQUIRES_HUMAN', reason: 'Ocena poniżej progu', triggers: ['userCausedDamage'] },
    proposedDecision: 'ACCEPTED',
    proposalLabel: 'Reklamacja uznana — naprawa lub wymiana',
    conflict: null,
    ...overrides,
  };
}

export function testCase(overrides: Partial<CaseDetail> = {}): CaseDetail {
  return {
    id: '5',
    number: 'SPR-0005',
    type: 'COMPLAINT',
    status: 'READY_FOR_CONFIRMATION',
    createdAt: '2026-07-01T10:00:00Z',
    businessDate: '2026-07-01',
    productName: 'Nexon X15',
    form: {
      orderId: 1001,
      productId: 11,
      category: 'laptop',
      model: 'Nexon X15',
      purchaseDate: '2025-11-03',
      reasonCategory: 'battery issue',
      description: 'Bateria spada do 50%.',
    },
    orderFound: true,
    orderSnapshot: singleItemOrder(),
    warnings: [],
    imageUrl: '/api/cases/5/image',
    latestEvaluation: testEvaluation(),
    messages: [
      {
        id: 'm1',
        role: 'assistant',
        parts: [{ type: 'text', text: '**Decyzja:** Reklamacja uznana' }],
        metadata: { kind: 'proposal', evaluationSequence: 1, createdAt: '2026-07-01T10:00:05Z' },
      },
    ],
    decision: null,
    actions: { canConfirm: true, canDecide: true, canReevaluate: true, canRetry: false },
    ...overrides,
  };
}

/** Minimal controllable stand-in for the browser EventSource. */
export class FakeEventSource {
  static instances: FakeEventSource[] = [];
  closed = false;
  private readonly listeners = new Map<string, ((e: Event) => void)[]>();

  constructor(readonly url: string) {
    FakeEventSource.instances.push(this);
  }

  addEventListener(type: string, listener: (e: Event) => void): void {
    this.listeners.set(type, [...(this.listeners.get(type) ?? []), listener]);
  }

  emit(type: string, data: unknown): void {
    const event = new MessageEvent(type, { data: JSON.stringify(data) });
    for (const l of this.listeners.get(type) ?? []) l(event);
  }

  close(): void {
    this.closed = true;
  }

  static factory = (url: string) => new FakeEventSource(url) as unknown as EventSource;

  static latest(): FakeEventSource {
    return FakeEventSource.instances[FakeEventSource.instances.length - 1];
  }
}
