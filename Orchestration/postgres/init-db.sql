-- Orchestration Saga — Database Initialisation
-- Each microservice owns its own database (Database-per-Service pattern)

CREATE DATABASE order_db_o;
CREATE DATABASE payment_db_o;
CREATE DATABASE inventory_db_o;
