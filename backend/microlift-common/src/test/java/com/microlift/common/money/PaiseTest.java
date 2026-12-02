package com.microlift.common.money;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class PaiseTest {

    @Test
    void rupeesBecomeWholePaise() {
        assertThat(Paise.fromRupees(10)).isEqualTo(1_000);
        assertThat(Paise.fromRupees(0.1 + 0.2)).isEqualTo(30);
        assertThat(Paise.fromRupees(1234.56)).isEqualTo(123_456);
        assertThat(Paise.fromRupees(19.999)).isEqualTo(2_000);
        assertThat(Paise.fromRupees(0.005)).isEqualTo(1);
        assertThat(Paise.fromRupees(300_000)).isEqualTo(30_000_000);
    }

    @Test
    void paiseBecomeRupeesForDisplay() {
        assertThat(Paise.toRupees(123_456)).isEqualTo(1234.56);
        assertThat(Paise.toRupees(1_000)).isEqualTo(10.0);
        assertThat(Paise.toRupees(0)).isZero();
    }

    @Test
    void aSumOfSmallGiftsIsExact() {
        long total = 0;
        for (int gift = 0; gift < 1_000; gift++) {
            total += Paise.fromRupees(0.10);
        }

        assertThat(total).isEqualTo(10_000);
        assertThat(Paise.toRupees(total)).isEqualTo(100.0);
    }

    @Test
    void somethingThatIsNotANumberIsRefused() {
        assertThatThrownBy(() -> Paise.fromRupees(Double.NaN)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Paise.fromRupees(Double.POSITIVE_INFINITY)).isInstanceOf(IllegalArgumentException.class);
    }
}
