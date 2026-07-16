-- Runs once, automatically, the first time the ShopSphere Postgres container
-- initializes its data volume (mounted at /docker-entrypoint-initdb.d/).
-- POSTGRES_USER/POSTGRES_PASSWORD from docker-compose.yml already created the
-- shopsphere_admin role and the first database (catalog_db) before this script runs.
-- This just creates the remaining per-service databases, owned by that same role.

CREATE DATABASE pricing_db OWNER shopsphere_admin;
CREATE DATABASE inventory_db OWNER shopsphere_admin;
CREATE DATABASE order_db OWNER shopsphere_admin;
CREATE DATABASE payment_db OWNER shopsphere_admin;
CREATE DATABASE shipping_db OWNER shopsphere_admin;
CREATE DATABASE batch_db OWNER shopsphere_admin;
