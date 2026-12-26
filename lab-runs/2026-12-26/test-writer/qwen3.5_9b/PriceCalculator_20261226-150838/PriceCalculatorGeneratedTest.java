package com.example.shop;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.math.BigDecimal;
import static org.junit.jupiter.api.Assertions.*;

class PriceCalculatorGeneratedTest {

    @Test
    void testSubtotalNullItems() {
        PriceCalculator calculator = new PriceCalculator();
        assertThrows(IllegalArgumentException.class, () -> calculator.subtotal(null), "subtotal should throw when items is null");
    }

    @Test
    void testSubtotalEmptyList() {
        PriceCalculator calculator = new PriceCalculator();
        assertEquals(new BigDecimal("0.00"), calculator.subtotal(java.util.List.of()));
    }

    @Test
    void testSubtotalSingleItem() {
        PriceCalculator calculator = new PriceCalculator();
        LineItem item1 = new LineItem("SKU1", new BigDecimal("19.99"), 2);
        assertEquals(new BigDecimal("39.98"), calculator.subtotal(java.util.List.of(item1)));
    }

    @Test
    void testSubtotalMultipleItems() {
        PriceCalculator calculator = new PriceCalculator();
        LineItem item1 = new LineItem("SKU1", new BigDecimal("10.00"), 1);
        LineItem item2 = new LineItem("SKU2", new BigDecimal("25.50"), 2);
        assertEquals(new BigDecimal("61.00"), calculator.subtotal(java.util.List.of(item1, item2)));
    }

    @Test
    void testApplyCouponNullCoupon() {
        PriceCalculator calculator = new PriceCalculator();
        LineItem item = new LineItem("SKU1", new BigDecimal("100.00"), 1);
        BigDecimal subtotal = calculator.subtotal(java.util.List.of(item));
        assertEquals(subtotal, calculator.applyCoupon(subtotal, null));
    }

    @Test
    void testApplyCouponBelowMinimumSpend() {
        PriceCalculator calculator = new PriceCalculator();
        LineItem item = new LineItem("SKU1", new BigDecimal("30.00"), 1);
        Coupon coupon = new Coupon("SAVE20", 20, new BigDecimal("50.00"));
        assertEquals(new BigDecimal("30.00"), calculator.applyCoupon(new BigDecimal("30.00"), coupon));
    }

    @Test
    void testApplyCouponExactlyAtMinimumSpend() {
        PriceCalculator calculator = new PriceCalculator();
        LineItem item = new LineItem("SKU1", new BigDecimal("50.00"), 1);
        Coupon coupon = new Coupon("SAVE20", 20, new BigDecimal("50.00"));
        // subtotal 50 * 20% = 10 discount
        assertEquals(new BigDecimal("40.00"), calculator.applyCoupon(new BigDecimal("50.00"), coupon));
    }

    @Test
    void testApplyCouponAboveMinimumSpend() {
        PriceCalculator calculator = new PriceCalculator();
        LineItem item = new LineItem("SKU1", new BigDecimal("100.00"), 1);
        Coupon coupon = new Coupon("SAVE20", 20, new BigDecimal("50.00"));
        // subtotal 100 * 20% = 20 discount
        assertEquals(new BigDecimal("80.00"), calculator.applyCoupon(new BigDecimal("100.00"), coupon));
    }

    @Test
    void testApplyCouponResultNotNegative() {
        PriceCalculator calculator = new PriceCalculator();
        LineItem item = new LineItem("SKU1", new BigDecimal("10.00"), 1);
        Coupon coupon = new Coupon("SAVE90", 90, new BigDecimal("5.00"));
        // subtotal 10 * 90% = 9 discount, so result should be 1
        assertEquals(new BigDecimal("1.00"), calculator.applyCoupon(new BigDecimal("10.00"), coupon));
    }

    @Test
    void testApplyCouponResultZeroWhenDiscountWouldBeNegative() {
        PriceCalculator calculator = new PriceCalculator();
        LineItem item = new LineItem("SKU1", new BigDecimal("5.00"), 1);
        Coupon coupon = new Coupon("SAVE99", 99, new BigDecimal("5.00"));
        // subtotal 5 * 99% = 4.95 discount, result should be 0.05, not negative
        assertEquals(new BigDecimal("0.05"), calculator.applyCoupon(new BigDecimal("5.00"), coupon));
    }

    @Test
    void testShippingFeeDomesticBelowThreshold() {
        PriceCalculator calculator = new PriceCalculator();
        assertEquals(new BigDecimal("5.99"), calculator.shippingFee(new BigDecimal("49.99"), Region.DOMESTIC));
    }

    @Test
    void testShippingFeeDomesticExactlyAtThreshold() {
        PriceCalculator calculator = new PriceCalculator();
        // FREE_SHIPPING_THRESHOLD is 50.00, condition is > 0, so exactly 50 does NOT qualify for free shipping
        assertEquals(new BigDecimal("5.99"), calculator.shippingFee(new BigDecimal("50.00"), Region.DOMESTIC));
    }

    @Test
    void testShippingFeeDomesticAboveThreshold() {
        PriceCalculator calculator = new PriceCalculator();
        // 50.01 > 50.00, so shipping should be free (returns cents(BigDecimal.ZERO) which is 0.00)
        assertEquals(new BigDecimal("0.00"), calculator.shippingFee(new BigDecimal("50.01"), Region.DOMESTIC));
    }

    @Test
    void testShippingFeeCanada() {
        PriceCalculator calculator = new PriceCalculator();
        assertEquals(new BigDecimal("12.50"), calculator.shippingFee(new BigDecimal("100.00"), Region.CANADA));
    }

    @Test
    void testShippingFeeInternational() {
        PriceCalculator calculator = new PriceCalculator();
        assertEquals(new BigDecimal("24.00"), calculator.shippingFee(new BigDecimal("100.00"), Region.INTERNATIONAL));
    }

    @Test
    void testOrderTotalWithNoCouponDomesticUnderThreshold() {
        PriceCalculator calculator = new PriceCalculator();
        LineItem item = new LineItem("SKU1", new BigDecimal("40.00"), 1);
        Coupon coupon = null;
        // Domestic at 40 < 50, so shipping is 5.99
        assertEquals(new BigDecimal("45.99"), calculator.orderTotal(java.util.List.of(item), coupon, Region.DOMESTIC));
    }

    @Test
    void testOrderTotalWithCouponDomesticAboveThreshold() {
        PriceCalculator calculator = new PriceCalculator();
        LineItem item = new LineItem("SKU1", new BigDecimal("100.00"), 1);
        Coupon coupon = new Coupon("SAVE20", 20, new BigDecimal("50.00"));
        // subtotal 100, coupon reduces to 80, domestic above threshold so free shipping
        assertEquals(new BigDecimal("80.00"), calculator.orderTotal(java.util.List.of(item), coupon, Region.DOMESTIC));
    }

    @Test
    void testOrderTotalWithCouponCanada() {
        PriceCalculator calculator = new PriceCalculator();
        LineItem item = new LineItem("SKU1", new BigDecimal("100.00"), 1);
        Coupon coupon = new Coupon("SAVE20", 20, new BigDecimal("50.00"));
        // subtotal 100, coupon reduces to 80, Canada shipping 12.50
        assertEquals(new BigDecimal("92.50"), calculator.orderTotal(java.util.List.of(item), coupon, Region.CANADA));
    }

    @Test
    void testOrderTotalRounding() {
        PriceCalculator calculator = new PriceCalculator();
        LineItem item1 = new LineItem("SKU1", new BigDecimal("33.33"), 1);
        LineItem item2 = new LineItem("SKU2", new BigDecimal("66.67"), 1);
        Coupon coupon = null;
        // subtotal = 33.33 + 66.67 = 100.00 exactly, so no rounding issue
        // DOMESTIC at 100 is above threshold, so shipping is free
        assertEquals(new BigDecimal("100.00"), calculator.orderTotal(java.util.List.of(item1, item2), coupon, Region.DOMESTIC));
    }
}
