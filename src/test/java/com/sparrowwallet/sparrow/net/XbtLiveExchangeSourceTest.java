package com.sparrowwallet.sparrow.net;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Currency;
import java.util.Date;
import java.util.Map;

public class XbtLiveExchangeSourceTest {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Currency USD = Currency.getInstance("USD");
    private static final Currency EUR = Currency.getInstance("EUR");

    @Test
    public void testLivePrices() throws Exception {
        ExchangeSource.XbtLivePrices prices = MAPPER.readValue("{\"time\":1797008004,\"USD\":133.23,\"EUR\":123.29,\"JPY\":21507}", ExchangeSource.XbtLivePrices.class);
        Instant now = Instant.ofEpochSecond(1797008004L + 60);

        Assertions.assertEquals(133.23, ExchangeSource.toCurrentRate(prices, USD, now));
        Assertions.assertEquals(123.29, ExchangeSource.toCurrentRate(prices, EUR, now));
        Assertions.assertNull(ExchangeSource.toCurrentRate(prices, Currency.getInstance("GBP"), now));
    }

    @Test
    public void testStalePricesAreRefused() throws Exception {
        ExchangeSource.XbtLivePrices prices = MAPPER.readValue("{\"time\":1797008004,\"USD\":133.23}", ExchangeSource.XbtLivePrices.class);
        Assertions.assertNull(ExchangeSource.toCurrentRate(prices, USD, Instant.ofEpochSecond(1797008004L + 2 * 3600)));
    }

    @Test
    public void testInvalidPricesAreRefused() throws Exception {
        ExchangeSource.XbtLivePrices prices = MAPPER.readValue("{\"time\":1797008004,\"USD\":0,\"EUR\":\"abc\"}", ExchangeSource.XbtLivePrices.class);
        Instant now = Instant.ofEpochSecond(1797008004L);
        Assertions.assertNull(ExchangeSource.toCurrentRate(prices, USD, now));
        Assertions.assertNull(ExchangeSource.toCurrentRate(prices, EUR, now));
    }

    @Test
    public void testDailyRates() throws Exception {
        ExchangeSource.XbtLiveDaily daily = MAPPER.readValue("{\"data\":[{\"date\":\"2026-09-01\",\"price_usd\":164.8},{\"date\":\"2026-09-02\",\"price_usd\":150.1},"
                + "{\"date\":\"bad\",\"price_usd\":1},{\"date\":\"2026-09-03\",\"price_usd\":-1}]}", ExchangeSource.XbtLiveDaily.class);
        ZoneId zone = ZoneId.systemDefault();
        Date start = Date.from(LocalDate.parse("2026-09-02").atStartOfDay(zone).toInstant());
        Date end = Date.from(LocalDate.parse("2026-09-30").atStartOfDay(zone).toInstant());

        Map<Date, Double> rates = ExchangeSource.toDailyRates(daily, start, end);
        Assertions.assertEquals(Map.of(start, 150.1), rates);
    }

    @Test
    public void testHistoryIsUsdOnly() {
        Assertions.assertTrue(ExchangeSource.XBT_LIVE.getHistoricalExchangeRates(EUR, new Date(0), new Date()).isEmpty());
    }
}
