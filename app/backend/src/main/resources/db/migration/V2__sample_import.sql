-- One-time import of the sample CSVs (ADR-004 §3.2). ${sampleDataDir} is set from SAMPLE_DATA_DIR at startup.
INSERT INTO products (id, name, category, price, supplier)
  SELECT CAST(id AS INT), name, category, CAST(price AS DECIMAL(12,2)), supplier
  FROM CSVREAD('${sampleDataDir}/csv/products.csv', NULL, 'charset=UTF-8');

INSERT INTO customers (id, name, country, created_at)
  SELECT CAST(id AS INT), name, country, CAST(created_at AS DATE)
  FROM CSVREAD('${sampleDataDir}/csv/customers.csv', NULL, 'charset=UTF-8');

INSERT INTO orders (id, customer_id, order_date, status)
  SELECT CAST(id AS INT), CAST(customer_id AS INT), CAST(order_date AS DATE), status
  FROM CSVREAD('${sampleDataDir}/csv/orders.csv', NULL, 'charset=UTF-8');

INSERT INTO order_items (id, order_id, product_id, quantity, unit_price)
  SELECT CAST(id AS INT), CAST(order_id AS INT), CAST(product_id AS INT), CAST(quantity AS INT), CAST(unit_price AS DECIMAL(12,2))
  FROM CSVREAD('${sampleDataDir}/csv/order_items.csv', NULL, 'charset=UTF-8');

INSERT INTO complaints (id, order_id, product_id, type, reason_category, created_at, resolved_at, decision, decision_source)
  SELECT CAST(id AS INT), CAST(order_id AS INT), CAST(product_id AS INT), type, reason_category,
         CAST(created_at AS DATE), CAST(NULLIF(resolved_at, '') AS DATE), decision, decision_source
  FROM CSVREAD('${sampleDataDir}/csv/complaints.csv', NULL, 'charset=UTF-8');
