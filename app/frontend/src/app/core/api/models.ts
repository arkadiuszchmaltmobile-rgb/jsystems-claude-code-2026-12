import type { UIMessage } from 'ai';

export type CaseType = 'COMPLAINT' | 'RETURN';
export type CaseStatus =
  | 'PROCESSING'
  | 'READY_FOR_CONFIRMATION'
  | 'REQUIRES_HUMAN'
  | 'NEEDS_INFO'
  | 'DECIDED';
export type Decision = 'ACCEPTED' | 'REJECTED' | 'PARTIAL_REFUND';
export type DecisionSource = 'AI' | 'HUMAN';
export type PipelineStep = 'IMAGE' | 'RULES' | 'JEV' | 'PROPOSAL';
export type StepState = 'PENDING' | 'RUNNING' | 'DONE' | 'FAILED' | 'SKIPPED';
export type RuleOutcome = 'PASS' | 'FAIL' | 'NO_DATA';

export interface Option {
  value: string;
  label: string;
}

export interface AppConfig {
  businessDate: string;
  categories: Option[];
  reasonCategories: Record<CaseType, Option[]>;
  maxImageMb: number;
  maxDescription: number;
}

export interface OrderItem {
  productId: number;
  name: string;
  category: string;
  quantity: number;
}

export interface OrderSummary {
  orderId: number;
  orderDate: string;
  status: string;
  customer: { id: number; name: string; country: string };
  items: OrderItem[];
  history: { complaints: number; returns: number; savedCases: number };
}

export interface CaseFormValue {
  type: CaseType;
  orderId?: number;
  productId?: number;
  category: string;
  model: string;
  purchaseDate: string;
  reasonCategory: string;
  description: string;
}

export interface CreatedCase {
  caseId: string;
  number: string;
}

export interface FieldWarning {
  field: 'category' | 'model' | 'purchaseDate';
  entered: string;
  order: string;
}

export interface ImageDescription {
  isElectronicDevice: boolean | null;
  usable: boolean | null;
  unusableReason: string | null;
  damageVisible: boolean | null;
  damageType: string | null;
  likelyCause: string | null;
  userCausedLikely: boolean | null;
  signsOfUse: string | null;
  complete: boolean | null;
  originalPackagingVisible: boolean | null;
  resaleableAsNew: boolean | null;
  summaryPl: string | null;
}

export interface RuleResult {
  id: string;
  name: string;
  outcome: RuleOutcome;
  value: string | null;
  hard: boolean;
}

export interface Judgment {
  name: string;
  label: string;
  value: string;
  valueLabel: string;
  probability: number;
  threshold: number;
  belowThreshold: boolean;
}

export interface Routing {
  outcome: string;
  reason: string;
  triggers: string[];
}

export interface Evaluation {
  sequence: number;
  steps: { name: PipelineStep; state: StepState }[];
  failedStep: string | null;
  failedStepLabel: string | null;
  imageDescription: ImageDescription | null;
  rules: RuleResult[];
  jev: Judgment[];
  routing: Routing | null;
  proposedDecision: Decision | null;
  proposalLabel: string | null;
  conflict: { present: boolean; descriptionPl: string | null } | null;
}

export interface CaseMessageMetadata {
  kind: 'proposal' | 'chat' | 'failure';
  evaluationSequence: number | null;
  createdAt: string;
}

export type CaseMessage = UIMessage<CaseMessageMetadata>;

export interface FinalDecision {
  final: Decision;
  source: DecisionSource;
  comment: string | null;
  decidedAt: string;
}

export interface CaseActions {
  canConfirm: boolean;
  canDecide: boolean;
  canReevaluate: boolean;
  canRetry: boolean;
}

export interface CaseDetail {
  id: string;
  number: string;
  type: CaseType;
  status: CaseStatus;
  createdAt: string;
  businessDate: string;
  productName: string;
  form: {
    orderId: number | null;
    productId: number | null;
    category: string;
    model: string;
    purchaseDate: string;
    reasonCategory: string;
    description: string | null;
  };
  orderFound: boolean | null;
  orderSnapshot: OrderSummary | null;
  warnings: FieldWarning[];
  imageUrl: string;
  latestEvaluation: Evaluation | null;
  messages: CaseMessage[];
  decision: FinalDecision | null;
  actions: CaseActions;
}

export interface CaseListItem {
  id: string;
  number: string;
  createdAt: string;
  type: CaseType;
  productName: string;
  proposedDecision: Decision | null;
  finalDecision: Decision | null;
  status: 'AWAITING' | 'DECIDED';
  decisionSource: DecisionSource | null;
}

export type DecisionRequest =
  | { action: 'CONFIRM' }
  | { action: 'DECIDE'; decision: Decision; comment: string };

export type ProgressEvent =
  | { type: 'step'; step: PipelineStep; state: StepState }
  | { type: 'done'; status: string }
  | { type: 'failed'; step: string; message: string };

export interface ProblemDetail {
  type?: string;
  title?: string;
  status?: number;
  detail?: string;
  errors?: { field: string; message: string }[];
}

export interface StatsRow {
  key: string;
  decisions: number;
  overrides: number;
  share: number;
}

export interface OverrideStats {
  from: string;
  to: string;
  total: StatsRow;
  byType: StatsRow[];
  byReasonCategory: StatsRow[];
  byProduct: StatsRow[];
}

export interface AnalyticsTableData {
  columns: string[];
  rows: unknown[][];
  truncated: boolean;
}

export type AnalyticsMessage = UIMessage<
  unknown,
  { table: AnalyticsTableData; sql: { text: string } }
>;
