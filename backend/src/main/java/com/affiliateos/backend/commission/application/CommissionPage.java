package com.affiliateos.backend.commission.application;

import java.util.List;

/** Uniform page envelope for 4.7 list endpoints (content/page/size/totalElements/totalPages). */
public record CommissionPage<T>(List<T> content, int page, int size, long totalElements, int totalPages) {
}
