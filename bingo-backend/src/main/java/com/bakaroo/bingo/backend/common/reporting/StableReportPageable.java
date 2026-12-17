package com.bakaroo.bingo.backend.common.reporting;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

public final class StableReportPageable {
    private StableReportPageable() { }

    public static Pageable withDefault(Pageable pageable, String defaultSortField) {
        if (pageable == null || pageable.isUnpaged()) {
            return PageRequest.of(0, 100, Sort.by(Sort.Order.desc(defaultSortField), Sort.Order.desc("id")));
        }
        Sort sort = pageable.getSort().isSorted()
                ? pageable.getSort()
                : Sort.by(Sort.Order.desc(defaultSortField));
        if (sort.stream().noneMatch(order -> "id".equals(order.getProperty()))) {
            sort = sort.and(Sort.by(Sort.Order.desc("id")));
        }
        return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), sort);
    }
}
