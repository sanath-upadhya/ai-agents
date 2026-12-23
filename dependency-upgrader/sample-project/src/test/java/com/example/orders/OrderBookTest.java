package com.example.orders;

import com.google.common.base.Objects;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OrderBookTest {

    @Test
    void ordersWithoutADeskGoToTheDefaultDesk() {
        Order order = new Order("A1", "PE-FUND-7", new BigDecimal("10"), null);
        assertEquals("UNASSIGNED", order.desk());
    }

    @Test
    void groupsOrdersByDesk() {
        OrderBook book = new OrderBook();
        book.add(new Order("A1", "PE-FUND-7", new BigDecimal("10"), "credit"));
        book.add(new Order("A2", "HF-ALPHA", new BigDecimal("5"), "credit"));
        book.add(new Order("A3", "PE-FUND-7", new BigDecimal("2.5"), "real-estate"));

        assertEquals(2, book.byDesk().get("credit").size());
        assertEquals(new BigDecimal("12.5"), book.totalFor("PE-FUND-7"));
    }

    @Test
    void testDataFallsBackToADefaultInstrument() {
        String instrument = Objects.firstNonNull(System.getProperty("sample.instrument"), "PE-FUND-7");
        Order order = new Order("A9", instrument, BigDecimal.ONE, "credit");
        assertEquals("PE-FUND-7", order.instrument());
    }

    @Test
    void toStringShowsTheOrder() {
        Order order = new Order("A1", "PE-FUND-7", new BigDecimal("10"), "credit");
        String text = order.toString();
        assertTrue(text.startsWith("Order{"), text);
        assertTrue(text.contains("id=A1"), text);
    }
}
