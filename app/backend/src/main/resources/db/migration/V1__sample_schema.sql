-- Sample data tables adapted from course-materials/exercise-data/schema.sql (ADR-004 §3.2):
-- same columns and names, ISO text dates as DATE, prices as DECIMAL(12,2), foreign keys added.
-- The application never writes to these tables (AC-51).
CREATE TABLE products (
  id        INT PRIMARY KEY,
  name      VARCHAR(100) NOT NULL,
  category  VARCHAR(30)  NOT NULL,
  price     DECIMAL(12,2) NOT NULL,
  supplier  VARCHAR(60)  NOT NULL
);

CREATE TABLE customers (
  id          INT PRIMARY KEY,
  name        VARCHAR(100) NOT NULL,
  country     CHAR(2)      NOT NULL,
  created_at  DATE         NOT NULL
);

CREATE TABLE orders (
  id           INT PRIMARY KEY,
  customer_id  INT  NOT NULL REFERENCES customers(id),
  order_date   DATE NOT NULL,
  status       VARCHAR(20) NOT NULL
);

CREATE TABLE order_items (
  id          INT PRIMARY KEY,
  order_id    INT NOT NULL REFERENCES orders(id),
  product_id  INT NOT NULL REFERENCES products(id),
  quantity    INT NOT NULL,
  unit_price  DECIMAL(12,2) NOT NULL
);

CREATE TABLE complaints (
  id               INT PRIMARY KEY,
  order_id         INT NOT NULL REFERENCES orders(id),
  product_id       INT NOT NULL REFERENCES products(id),
  type             VARCHAR(20) NOT NULL,
  reason_category  VARCHAR(40) NOT NULL,
  created_at       DATE NOT NULL,
  resolved_at      DATE,
  decision         VARCHAR(20) NOT NULL,
  decision_source  VARCHAR(10) NOT NULL
);
