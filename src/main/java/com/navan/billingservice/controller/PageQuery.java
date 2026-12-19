package com.navan.billingservice.controller;

import com.navan.billingservice.exception.InvalidPageException;

public record PageQuery(int limit, int offset) {

	public static PageQuery of(Integer limit, Integer offset) {
		int resolvedLimit = limit == null ? 50 : limit;
		int resolvedOffset = offset == null ? 0 : offset;
		if (resolvedLimit < 1 || resolvedLimit > 100 || resolvedOffset < 0) {
			throw new InvalidPageException();
		}
		return new PageQuery(resolvedLimit, resolvedOffset);
	}

}
