package com.stockempresas.shared;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/** The page of a list, as the screen asks for it. PageRequestFactory reads the sort. */
public record PageQuery(
		@Min(value = 0, message = "Tiene que ser cero o más")
		@Max(value = 1_000_000, message = "Puede ser hasta 1.000.000") Integer page,
		@Min(value = 1, message = "Tiene que ser uno o más") @Max(value = 100, message = "Puede ser hasta 100") Integer size,
		String sort) {

	public PageQuery {
		page = page == null ? 0 : page;
		size = size == null ? 20 : size;
	}

	/** For a list that has only one order. An empty sort asks for none. */
	public void refuseSort() {
		if (sort != null && !sort.isEmpty()) {
			throw new InvalidFieldException("sort", "Esta lista no se puede ordenar");
		}
	}

}
