package com.shopsphere.batchservice.settlement;

import org.springframework.jdbc.core.RowMapper;

import java.sql.ResultSet;
import java.sql.SQLException;

public class OrderSettlementRowMapper implements RowMapper<OrderSettlementInput> {
    @Override
    public OrderSettlementInput mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new OrderSettlementInput(
                rs.getLong("id"),
                rs.getString("customer_id"),
                rs.getBigDecimal("items_subtotal"),
                rs.getBoolean("expedited"),
                rs.getTimestamp("created_at").toInstant()
        );
    }
}
