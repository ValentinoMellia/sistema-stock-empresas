package com.stockempresas.account;

import java.util.Collection;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import com.stockempresas.account.AppUserRepository.UserName;

/**
 * The names of the people, for the modules that only keep their ids. It does not check who asks:
 * the ids must come from rows that the person can see.
 */
@Component
public class UserDirectory {

	private final AppUserRepository users;

	UserDirectory(AppUserRepository users) {
		this.users = users;
	}

	/** The name of each id. One query, however many there are. */
	public Map<Long, String> namesOf(Collection<Long> ids) {
		return users.findNames(ids).stream().collect(Collectors.toMap(UserName::getId, UserName::getName));
	}

	/**
	 * Who did something, as a company can see it: the name of its own people and, of the others, only their
	 * company. One query, however many there are.
	 */
	public Map<Long, Author> authorsSeenBy(Long companyId, Collection<Long> ids) {
		return users.findNamesSeenBy(companyId, ids).stream()
			.collect(Collectors.toMap(UserName::getId, found -> new Author(found.getName(), found.getOtherCompany())));
	}

	/** Only one of the two: the person, or the company when it is another one. */
	public record Author(String user, String otherCompany) {
	}

}
