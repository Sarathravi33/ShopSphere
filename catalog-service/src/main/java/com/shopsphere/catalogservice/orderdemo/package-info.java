/**
 * Throwaway demonstration harness for the Phase 1 N+1 reproduce-then-fix exercise
 * only. This is NOT the real Order domain — that arrives in Phase 5 (order-service)
 * with its own dedicated order_db, Saga orchestration, and lifecycle. Everything here
 * exists solely so {@link com.shopsphere.catalogservice.orderdemo.OrderDemoService}
 * has something concrete to load N+1-style.
 */
package com.shopsphere.catalogservice.orderdemo;
