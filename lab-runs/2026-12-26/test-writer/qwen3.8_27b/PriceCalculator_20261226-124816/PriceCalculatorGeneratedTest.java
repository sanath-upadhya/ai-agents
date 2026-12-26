package com.example.shop;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;

import java.math.BigDecimal;
import java.util.List;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.*;

class PriceCalculatorGeneratedTest {

    private PriceCalculator calculator;

    @BeforeEach
    void setUp() {
        calculator = new PriceCalculator();
    }

    // --- subtotal tests ---

    @Test
    void subtotal_withMultipleItems_sumsCorrectly() {
        List<LineItem> items = List.of(
            new LineItem("SKU1", new BigDecimal("10.00"), 2),
            new LineItem("SKU2", new BigDecimal("5.50"), 3)
        );
        BigDecimal result = calculator.subtotal(items);
        // 10.00*2 + 5.50*3 = 20.00 + 16.50 = 36.50
        assertEquals(new BigDecimal("36.50"), result);
    }

    @Test
    void subtotal_emptyList_returnsZero() {
        BigDecimal result = calculator.subtotal(Collections.emptyList());
        assertEquals(new BigDecimal("0.00"), result);
    }

    @Test
    void subtotal_nullItems_throwsIllegalArgumentException() {
        assertThrows(IllegalArgumentException.class, () -> calculator.subtotal(null));
    }

    @Test
    void subtotal_roundsToCents() {
        // 0.333 * 3 = 0.999 -> rounds to 1.00
        List<LineItem> items = List.of(
            new LineItem("SKU1", new BigDecimal("0.333"), 3)
        );
        BigDecimal result = calculator.subtotal(items);
        assertEquals(new BigDecimal("1.00"), result);
    }

    // --- applyCoupon tests ---

    @Test
    void applyCoupon_nullCoupon_returnsSubtotal() {
        BigDecimal result = calculator.applyCoupon(new BigDecimal("100.00"), null);
        assertEquals(new BigDecimal("100.00"), result);
    }

    @Test
    void applyCoupon_belowMinimumSpend_returnsSubtotal() {
        Coupon coupon = new Coupon("SAVE10", 10, new BigDecimal("50.00"));
        BigDecimal result = calculator.applyCoupon(new BigDecimal("40.00"), coupon);
        assertEquals(new BigDecimal("40.00"), result);
    }

    @Test
    void applyCoupon_atMinimumSpend_appliesDiscount() {
        Coupon coupon = new Coupon("SAVE20", 20, new BigDecimal("50.00"));
        BigDecimal result = calculator.applyCoupon(new BigDecimal("50.00"), coupon);
        // 50 - 50*20/100 = 50 - 10 = 40.00
        assertEquals(new BigDecimal("40.00"), result);
    }

    @Test
    void applyCoupon_aboveMinimumSpend_appliesDiscount() {
        Coupon coupon = new Coupon("SAVE25", 25, new BigDecimal("30.00"));
        BigDecimal result = calculator.applyCoupon(new BigDecimal("100.00"), coupon);
        // 100 - 100*25/100 = 100 - 25 = 75.00
        assertEquals(new BigDecimal("75.00"), result);
    }

    @Test
    void applyCoupon_100PercentOff_neverBelowZero() {
        Coupon coupon = new Coupon("FREE", 100, new BigDecimal("0.00"));
        BigDecimal result = calculator.applyCoupon(new BigDecimal("5.00"), coupon);
        assertEquals(new BigDecimal("0.00"), result);
    }

    // --- shippingFee tests ---

    @Test
    void shippingFee_domestic_aboveThreshold_freeShipping() {
        BigDecimal result = calculator.shippingFee(new BigDecimal("60.00"), Region.DOMESTIC);
        assertEquals(new BigDecimal("0.00"), result);
    }

    @Test
    void shippingFee_domestic_belowThreshold_chargesFee() {
        BigDecimal result = calculator.shippingFee(new BigDecimal("40.00"), Region.DOMESTIC);
        assertEquals(new BigDecimal("5.99"), result);
    }

    @Test
    void shippingFee_canada_chargesCanadaFee() {
        BigDecimal result = calculator.shippingFee(new BigDecimal("10.00"), Region.CANADA);
        assertEquals(new BigDecimal("12.50"), result);
    }

    @Test
    void shippingFee_international_chargesInternationalFee() {
        BigDecimal result = calculator.shippingFee(new BigDecimal("10.00"), Region.INTERNATIONAL);
        assertEquals(new BigDecimal("24.00"), result);
    }

    // --- orderTotal tests ---

    @Test
    void orderTotal_basicScenario() {
        List<LineItem> items = List.of(
            new LineItem("SKU1", new BigDecimal("20.00"), 1)
        );
        Coupon coupon = new Coupon("SAVE10", 10, new BigDecimal("20.00"));
        // subtotal = 20.00, after 10% coupon = 18.00, shipping domestic < 50 = 5.99
        // total = 18.00 + 5.99 = 23.99
        BigDecimal result = calculator.orderTotal(items, coupon, Region.DOMESTIC);
        assertEquals(new BigDecimal("23.99"), result);
    }

    @Test
    void orderTotal_withFreeShipping() {
        List<LineItem> items = List.of(
            new LineItem("SKU1", new BigDecimal("60.00"), 1)
        );
        // subtotal = 60.00, no coupon, domestic shipping free
        BigDecimal result = calculator.orderTotal(items, null, Region.DOMESTIC);
        assertEquals(new BigDecimal("60.00"), result);
    }

    @Test
    void orderTotal_internationalShipping() {
        List<LineItem> items = List.of(
            new LineItem("SKU1", new BigDecimal("10.00"), 1)
        );
        // subtotal = 10.00, no coupon, international shipping = 24.00
        // total = 10.00 + 24.00 = 34.00
        BigDecimal result = calculator.orderTotal(items, null, Region.INTERNATIONAL);
        assertEquals(new BigDecimal("34.00"), result);
    }

    @Test
    void orderTotal_emptyOrder() {
        // empty order: subtotal = 0, no coupon, domestic shipping = 5.99
        BigDecimal result = calculator.orderTotal(Collections.emptyList(), null, Region.DOMESTIC);
        assertEquals(new BigDecimal("5.99"), result);
    }
}
