-- Case storage (ADR-004 §4). JSON details are stored as CLOB text (ADR-004 fallback for the JSON type).
CREATE SEQUENCE case_number_seq START WITH 1;

CREATE TABLE cases (
  id                 UUID PRIMARY KEY,
  number             VARCHAR(12)   NOT NULL UNIQUE,
  type               VARCHAR(10)   NOT NULL,
  order_id           INT,
  order_found        BOOLEAN,
  product_id         INT,
  product_name       VARCHAR(120)  NOT NULL,
  category           VARCHAR(30)   NOT NULL,
  model              VARCHAR(120)  NOT NULL,
  purchase_date      DATE          NOT NULL,
  reason_category    VARCHAR(40)   NOT NULL,
  description        VARCHAR(2000),
  order_snapshot     CLOB,
  warnings           CLOB          NOT NULL,
  image_path         VARCHAR(255)  NOT NULL,
  status             VARCHAR(30)   NOT NULL,
  proposed_decision  VARCHAR(20),
  final_decision     VARCHAR(20),
  decision_source    VARCHAR(10),
  decision_comment   VARCHAR(2000),
  decided_at         TIMESTAMP WITH TIME ZONE,
  business_date      DATE          NOT NULL,
  created_at         TIMESTAMP WITH TIME ZONE NOT NULL,
  updated_at         TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX idx_cases_created ON cases(created_at DESC);
CREATE INDEX idx_cases_status ON cases(status);
CREATE INDEX idx_cases_order ON cases(order_id);

CREATE TABLE case_evaluations (
  id                 UUID PRIMARY KEY,
  case_id            UUID NOT NULL REFERENCES cases(id),
  sequence           INT  NOT NULL,
  mode               VARCHAR(12) NOT NULL,
  steps              CLOB NOT NULL,
  failed_step        VARCHAR(20),
  image_description  CLOB,
  rule_results       CLOB,
  jev_judgments      CLOB,
  jev_raw            CLOB,
  thresholds         CLOB NOT NULL,
  routing_outcome    VARCHAR(30),
  routing_reason     VARCHAR(1000),
  routing_triggers   CLOB,
  proposed_decision  VARCHAR(20),
  proposal_label     VARCHAR(80),
  conflict           CLOB,
  business_date      DATE NOT NULL,
  created_at         TIMESTAMP WITH TIME ZONE NOT NULL,
  finished_at        TIMESTAMP WITH TIME ZONE,
  CONSTRAINT uq_case_eval_seq UNIQUE (case_id, sequence)
);

CREATE TABLE case_messages (
  id             VARCHAR(40) PRIMARY KEY,
  case_id        UUID NOT NULL REFERENCES cases(id),
  role           VARCHAR(12) NOT NULL,
  kind           VARCHAR(12) NOT NULL,
  text           CLOB NOT NULL,
  evaluation_id  UUID,
  created_at     TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX idx_case_messages ON case_messages(case_id, created_at);
