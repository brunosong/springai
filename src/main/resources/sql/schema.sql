-- 18장 텍스트→SQL 실습용 작은 쇼핑몰 DB (H2 메모리)

CREATE TABLE customers (
                           id        BIGINT PRIMARY KEY,
                           name      VARCHAR(50)  NOT NULL,
                           city      VARCHAR(30)  NOT NULL,
                           joined_at DATE         NOT NULL
);
COMMENT ON TABLE customers IS '고객';
COMMENT ON COLUMN customers.city IS '사는 도시 (서울, 부산, 대구, 광주)';
COMMENT ON COLUMN customers.joined_at IS '가입일';

CREATE TABLE customer_contacts (
                                   customer_id BIGINT PRIMARY KEY REFERENCES customers (id),
                                   email       VARCHAR(100) NOT NULL,
                                   phone       VARCHAR(20)  NOT NULL
);
COMMENT ON TABLE customer_contacts IS '고객 연락처 (개인정보)';

CREATE TABLE products (
                          id       BIGINT PRIMARY KEY,
                          name     VARCHAR(100) NOT NULL,
                          category VARCHAR(30)  NOT NULL,
                          price    INT          NOT NULL
);
COMMENT ON TABLE products IS '상품';
COMMENT ON COLUMN products.category IS '분류 (노트북, 모니터, 키보드, 마우스)';
COMMENT ON COLUMN products.price IS '정가 (원)';

CREATE TABLE orders (
                        id          BIGINT PRIMARY KEY,
                        customer_id BIGINT      NOT NULL REFERENCES customers (id),
                        status      VARCHAR(20) NOT NULL,
                        ordered_at  DATE        NOT NULL
);
COMMENT ON TABLE orders IS '주문';
COMMENT ON COLUMN orders.status IS '주문 상태 코드: PAID(결제 완료), SHIPPED(배송 중), DELIVERED(배송 완료), CANCELLED(취소)';
COMMENT ON COLUMN orders.ordered_at IS '주문일';

CREATE TABLE order_items (
                             order_id   BIGINT NOT NULL REFERENCES orders (id),
                             product_id BIGINT NOT NULL REFERENCES products (id),
                             quantity   INT    NOT NULL,
                             unit_price INT    NOT NULL,
                             PRIMARY KEY (order_id, product_id)
);
COMMENT ON TABLE order_items IS '주문에 담긴 상품 (한 주문에 여러 줄)';
COMMENT ON COLUMN order_items.unit_price IS '주문할 때의 개당 가격 (원). 할인 때문에 products.price 와 다를 수 있다';

-- 에이전트가 쓰는 읽기 전용 계정. 연락처 표에는 권한을 주지 않는다.
CREATE USER reader PASSWORD 'reader';
GRANT SELECT ON customers, products, orders, order_items TO reader;