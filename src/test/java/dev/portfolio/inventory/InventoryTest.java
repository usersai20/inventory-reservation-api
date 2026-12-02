package dev.portfolio.inventory;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.when;

@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:inventory-test;MODE=MySQL;DB_CLOSE_DELAY=-1",
    "inventory.sweep-ms=3600000"
})
class InventoryTest {
    @Autowired InventoryService inventory;
    @MockBean Clock clock;
    private final Instant start = Instant.parse("2026-01-01T00:00:00Z");

    @BeforeEach
    void setTime() {
        when(clock.instant()).thenReturn(start);
        when(clock.millis()).thenReturn(start.toEpochMilli());
    }

    @Test
    void onlyOneConcurrentRequestCanReserveLastItem() throws Exception {
        inventory.createStock("LAST", 1);
        var ready = new CountDownLatch(2);
        var go = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> reserveTogether(ready, go));
            var second = executor.submit(() -> reserveTogether(ready, go));
            boolean bothReady = ready.await(5, TimeUnit.SECONDS);
            go.countDown();
            assertThat(bothReady).isTrue();
            assertThat(List.of(first.get(5, TimeUnit.SECONDS), second.get(5, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(HttpStatus.CREATED, HttpStatus.CONFLICT);
        }
        assertThat(inventory.stock("LAST").available()).isZero();
    }

    private HttpStatus reserveTogether(CountDownLatch ready, CountDownLatch go) throws Exception {
        ready.countDown();
        assertThat(go.await(5, TimeUnit.SECONDS)).isTrue();
        try {
            inventory.reserve("LAST", 1);
            return HttpStatus.CREATED;
        } catch (ResponseStatusException e) {
            return HttpStatus.valueOf(e.getStatusCode().value());
        }
    }

    @Test
    void expiryRestoresStockOnceAndLeavesConfirmedHoldsAlone() {
        inventory.createStock("EXPIRY", 3);
        var confirmed = inventory.reserve("EXPIRY", 1);
        var expired = inventory.reserve("EXPIRY", 2);
        inventory.confirm(confirmed.id());

        var deadline = start.plusSeconds(300);
        when(clock.instant()).thenReturn(deadline);
        when(clock.millis()).thenReturn(deadline.toEpochMilli());
        assertThatThrownBy(() -> inventory.confirm(expired.id()))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
        inventory.releaseExpired();
        inventory.releaseExpired();

        assertThat(inventory.stock("EXPIRY").available()).isEqualTo(2);
        assertThat(inventory.reservation(expired.id()).status()).isEqualTo("EXPIRED");
        assertThat(inventory.confirm(confirmed.id()).status()).isEqualTo("CONFIRMED");
    }
}
