package com.shopsphere.batchservice.priceupdate;

import org.springframework.jdbc.core.RowMapper;

import java.sql.ResultSet;
import java.sql.SQLException;

public class StagedPriceUpdateRowMapper implements RowMapper<StagedPriceUpdateInput> {
    @Override
    public StagedPriceUpdateInput mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new StagedPriceUpdateInput(
                rs.getString("sku"),
                rs.getString("name"),
                rs.getString("category"),
                rs.getBigDecimal("price")
        );
    }
}
