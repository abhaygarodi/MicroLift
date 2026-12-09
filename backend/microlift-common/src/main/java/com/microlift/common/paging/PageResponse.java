package com.microlift.common.paging;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.function.Function;

/**
 * One page of a longer list. Every endpoint that pages answers in this shape and takes the
 * same two parameters, {@code page} (from 0) and {@code size}.
 *
 * @param items the entries on this page, in the list's order
 * @param page which page this is, counting from 0
 * @param size how many entries a page holds at most
 * @param totalItems how many entries the whole list has
 * @param totalPages how many pages the whole list has (0 when it is empty)
 */
@Schema(description = "One page of a longer list")
public record PageResponse<T>(List<T> items, int page, int size, long totalItems, int totalPages) {

    /** The largest page anyone may ask for. */
    public static final int MAX_SIZE = 100;

    public PageResponse {
        items = List.copyOf(items);
    }

    public static <T> PageResponse<T> of(List<T> items, int page, int size, long totalItems) {
        int totalPages = size <= 0 ? 0 : (int) ((totalItems + size - 1) / size);
        return new PageResponse<>(items, page, size, totalItems, totalPages);
    }

    /** The same page with each entry turned into something else. */
    public <R> PageResponse<R> map(Function<? super T, ? extends R> mapper) {
        return new PageResponse<>(items.stream().<R>map(mapper).toList(), page, size, totalItems, totalPages);
    }
}
