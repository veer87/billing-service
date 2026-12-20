package com.navan.billingservice.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import com.navan.billingservice.exception.InvalidPageException;

class PageQueryTest {

	@Test
	void defaultsLimitAndOffset() {
		assertThat(PageQuery.of(null, null)).isEqualTo(new PageQuery(50, 0));
	}

	@Test
	void acceptsTheInclusiveBounds() {
		assertThat(PageQuery.of(1, 0)).isEqualTo(new PageQuery(1, 0));
		assertThat(PageQuery.of(100, 25)).isEqualTo(new PageQuery(100, 25));
	}

	@Test
	void rejectsLimitAndOffsetOutsideTheBounds() {
		assertThatThrownBy(() -> PageQuery.of(0, 0)).isInstanceOf(InvalidPageException.class);
		assertThatThrownBy(() -> PageQuery.of(101, 0)).isInstanceOf(InvalidPageException.class);
		assertThatThrownBy(() -> PageQuery.of(1, -1)).isInstanceOf(InvalidPageException.class);
	}

}
