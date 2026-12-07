CREATE TABLE customers (
  id BIGINT AUTO_INCREMENT PRIMARY KEY, email VARCHAR(255) NOT NULL UNIQUE,
  password VARCHAR(255) NOT NULL, name VARCHAR(255) NOT NULL, role VARCHAR(255) NOT NULL
);
CREATE TABLE products (
  id BIGINT AUTO_INCREMENT PRIMARY KEY, version BIGINT NOT NULL, title VARCHAR(255) NOT NULL, author VARCHAR(255),
  kind VARCHAR(255) NOT NULL, genre VARCHAR(255) NOT NULL, description VARCHAR(1500) NOT NULL,
  price_paise BIGINT NOT NULL, rental_daily_paise BIGINT NOT NULL, stock INT NOT NULL,
  rental_stock INT NOT NULL, active BOOLEAN NOT NULL, colour VARCHAR(255),
  CHECK (stock >= 0 AND rental_stock >= 0 AND price_paise > 0 AND rental_daily_paise >= 0)
);
CREATE TABLE shop_orders (
  id VARCHAR(255) PRIMARY KEY, customer_id BIGINT NOT NULL, checkout_key VARCHAR(255) NOT NULL,
  state VARCHAR(255) NOT NULL, fulfilment VARCHAR(255) NOT NULL, delivery_kind VARCHAR(255), customer_name VARCHAR(255),
  email VARCHAR(255), phone VARCHAR(255), address VARCHAR(255), city VARCHAR(255), region VARCHAR(255),
  pincode VARCHAR(255), gift_message VARCHAR(500), total_paise BIGINT NOT NULL,
  shipping_paise BIGINT NOT NULL, deposit_paise BIGINT NOT NULL,
  created_at TIMESTAMP(6), expires_at TIMESTAMP(6), provider_order_id VARCHAR(255) UNIQUE,
  payment_id VARCHAR(255) UNIQUE, shipment_id VARCHAR(255), shipping_status VARCHAR(255),
  email_status VARCHAR(255), sms_status VARCHAR(255), rentals_returned BOOLEAN NOT NULL,
  deposit_refund_id VARCHAR(255),
  UNIQUE (customer_id, checkout_key), FOREIGN KEY (customer_id) REFERENCES customers(id)
);
CREATE TABLE order_lines (
  id BIGINT AUTO_INCREMENT PRIMARY KEY, order_id VARCHAR(255) NOT NULL,
  product_id BIGINT, title VARCHAR(255), mode VARCHAR(255), quantity INT NOT NULL,
  rental_days INT NOT NULL, unit_paise BIGINT NOT NULL, due_date DATE,
  FOREIGN KEY (order_id) REFERENCES shop_orders(id), FOREIGN KEY (product_id) REFERENCES products(id)
);
CREATE TABLE reading_slots (
  id VARCHAR(255) PRIMARY KEY, slot_day DATE, slot_hour INT NOT NULL, reserved INT NOT NULL,
  CHECK (reserved >= 0 AND reserved <= 12)
);
CREATE TABLE bookings (
  id VARCHAR(255) PRIMARY KEY, customer_id BIGINT, customer_name VARCHAR(255), slot_id VARCHAR(255),
  slot_day DATE, slot_hour INT NOT NULL, seats INT NOT NULL, cancelled BOOLEAN NOT NULL,
  FOREIGN KEY (customer_id) REFERENCES customers(id), FOREIGN KEY (slot_id) REFERENCES reading_slots(id)
);
CREATE INDEX orders_customer ON shop_orders(customer_id, created_at);
CREATE INDEX orders_expiry ON shop_orders(state, expires_at);
CREATE INDEX bookings_slot ON bookings(slot_id);
