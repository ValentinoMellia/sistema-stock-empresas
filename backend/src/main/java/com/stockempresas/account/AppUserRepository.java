package com.stockempresas.account;

import java.util.Optional;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

interface AppUserRepository extends Repository<AppUser, Long> {

	@Query("select u from AppUser u left join fetch u.company where u.email = :email")
	Optional<AppUser> findByEmail(String email);

}
