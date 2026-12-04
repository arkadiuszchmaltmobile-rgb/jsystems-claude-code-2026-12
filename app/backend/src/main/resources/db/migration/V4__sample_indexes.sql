-- Indexes needed by order lookup and customer history (ADR-004 §3.2).
CREATE INDEX idx_orders_customer ON orders(customer_id);
CREATE INDEX idx_order_items_order ON order_items(order_id);
CREATE INDEX idx_complaints_order ON complaints(order_id);
CREATE INDEX idx_complaints_product ON complaints(product_id);
CREATE INDEX idx_products_name ON products(name);
