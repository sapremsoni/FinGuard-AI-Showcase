package com.finguard.notification;

import com.finguard.common.ApiFailure;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class NotificationCursorTest {
    @Test
    void acceptsOnlyCanonicalDecimalCursors() {
        assertThat(NotificationController.sequence(null)).isNull();
        assertThat(NotificationController.sequence("0")).isZero();
        assertThat(NotificationController.sequence("9223372036854775807")).isEqualTo(Long.MAX_VALUE);
        for (var invalid : new String[]{"-1", "00", "1e3", "", "9223372036854775808"}) {
            assertThatThrownBy(() -> NotificationController.sequence(invalid)).isInstanceOf(ApiFailure.class);
        }
    }

    @Test
    void replayIncludesExactlyTheLastWindow() {
        assertThat(NotificationStream.stale(1, 251)).isFalse();
        assertThat(NotificationStream.stale(0, 251)).isTrue();
        assertThat(NotificationStream.stale(252, 251)).isTrue();
        assertThat(NotificationStream.stale(0, 0)).isFalse();
    }
}
