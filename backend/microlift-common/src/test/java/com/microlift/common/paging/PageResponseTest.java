package com.microlift.common.paging;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class PageResponseTest {

    @Test
    void countsThePagesARoundedUpShareOfTheItems() {
        assertThat(PageResponse.of(List.of(), 0, 10, 0).totalPages()).isZero();
        assertThat(PageResponse.of(List.of("a"), 0, 10, 1).totalPages()).isEqualTo(1);
        assertThat(PageResponse.of(List.of("a"), 0, 10, 10).totalPages()).isEqualTo(1);
        assertThat(PageResponse.of(List.of("a"), 1, 10, 11).totalPages()).isEqualTo(2);
    }

    @Test
    void mapsTheEntriesAndKeepsWhereThePageIs() {
        PageResponse<Integer> lengths = PageResponse.of(List.of("one", "three"), 2, 2, 7).map(String::length);

        assertThat(lengths.items()).containsExactly(3, 5);
        assertThat(lengths).extracting(PageResponse::page, PageResponse::size, PageResponse::totalItems,
                PageResponse::totalPages).containsExactly(2, 2, 7L, 4);
    }

    @Test
    void keepsItsOwnCopyOfTheEntries() {
        List<String> items = new ArrayList<>(List.of("a"));
        PageResponse<String> page = PageResponse.of(items, 0, 10, 1);

        items.add("b");

        assertThat(page.items()).containsExactly("a");
    }
}
