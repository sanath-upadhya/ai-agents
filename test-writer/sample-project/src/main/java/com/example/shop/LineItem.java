package com.example.shop;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * One line of an order: a product, its price and how many were bought.
 *
 * @param sku       the product code, never blank
 * @param unitPrice the price of one unit, zero or more
 * @param quantity  how many, at least 1
 */
public record LineItem(String sku, BigDecimal unitPrice, int quantity) {

    public LineItem {
        if (sku == null || sku.isBlank()) {
            throw new IllegalArgumentException("sku must not be blank");
        }
        Objects.requireNonNull(unitPrice, "unitPrice");
        if (unitPrice.signum() < 0) {
            throw new IllegalArgumentException("unitPrice must not be negative");
        }
        if (quantity < 1) {
            throw new IllegalArgumentException("quantity must be at least 1");
        }
    }

    /** The price of this line: unit price times quantity. */
    public BigDecimal total() {
        return unitPrice.multiply(BigDecimal.valueOf(quantity));
    }
}
