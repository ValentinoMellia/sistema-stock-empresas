package com.stockempresas.shared;

import java.util.Arrays;
import java.util.List;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

/** Builds the page of one list. Only the fields given here can be sorted by. */
public class PageRequestFactory {

	private final List<Sort.Order> allowed;

	/** The first order is the one used when the screen asks for none. */
	public PageRequestFactory(Sort.Order... allowed) {
		this.allowed = Arrays.asList(allowed);
	}

	/**
	 * A sort by a field that is not allowed, or written another way, is a 400 on "sort": otherwise the screen
	 * could order by, and so guess, data that the list does not show.
	 */
	public Pageable create(PageQuery query) {
		Sort.Order order = query.sort() == null || query.sort().isEmpty() ? allowed.getFirst() : read(query.sort());
		// Without the id, two rows that tie could repeat or disappear between pages.
		return PageRequest.of(query.page(), query.size(), Sort.by(order, Sort.Order.asc("id")));
	}

	/** Such as "name,asc". */
	private Sort.Order read(String sort) {
		String[] parts = sort.split(",", -1);
		if (parts.length == 2) {
			var direction = Sort.Direction.fromOptionalString(parts[1]);
			var order = allowed.stream().filter(field -> field.getProperty().equals(parts[0])).findFirst();
			if (direction.isPresent() && order.isPresent()) {
				return order.get().with(direction.get());
			}
		}
		throw new InvalidFieldException("sort", "El valor no es válido.");
	}

}
