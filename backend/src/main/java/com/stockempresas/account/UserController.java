package com.stockempresas.account;

import jakarta.validation.Valid;

import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import com.stockempresas.shared.PageQuery;

/** The people of the company of whoever asks. */
@Tag(name = "Usuarios", description = "Las personas de mi empresa.")
@RestController
@RequestMapping("/api/v1/users")
class UserController {

	private final UserService users;

	UserController(UserService users) {
		this.users = users;
	}

	@Operation(summary = "Listar usuarios",
			description = "Nombre, mail, rol y si está activo. Quién puede: supervisor o administrador.")
	@GetMapping
	PagedModel<UserResponse> list(@AuthenticationPrincipal SignedInUser user, @Valid PageQuery page) {
		return new PagedModel<>(users.list(user, page).map(UserResponse::of));
	}

	/**
	 * Somebody of another company is a 404, and leaving the company without an administrator a 409 LAST_ADMIN.
	 */
	@Operation(summary = "Cambiar un rol",
			description = "La empresa no puede quedar sin un administrador activo. Quién puede: administrador.")
	@PutMapping("/{id}/role")
	UserResponse changeRole(@AuthenticationPrincipal SignedInUser user, @PathVariable Long id,
			@Valid @RequestBody ChangeRoleRequest request) {
		return UserResponse.of(users.changeRole(user, id, request.newRole()));
	}

	/** The person is not deleted: what they did keeps their name. The last active administrator: 409 LAST_ADMIN. */
	@Operation(summary = "Dar de baja",
			description = "La persona deja de poder entrar y su sesión deja de servir. Si es el último "
				+ "administrador activo: 409 LAST_ADMIN. Quién puede: administrador.")
	@PostMapping("/{id}/deactivate")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void deactivate(@AuthenticationPrincipal SignedInUser user, @PathVariable Long id) {
		users.deactivate(user, id);
	}

}
