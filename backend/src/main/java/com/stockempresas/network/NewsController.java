package com.stockempresas.network;

import jakarta.validation.Valid;

import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import com.stockempresas.account.SignedInUser;
import com.stockempresas.shared.FixedOrder;
import com.stockempresas.shared.PageQuery;

/** What changed in what the suppliers of the company of the session offer. */
@Tag(name = "Novedades", description = "Los cambios en lo que ofrecen mis proveedores.")
@RestController
@RequestMapping("/api/v1/news")
class NewsController {

	private final NewsService news;

	NewsController(NewsService news) {
		this.news = news;
	}

	@Operation(summary = "Listar novedades",
			description = "Productos y precios que cambiaron, con cuáles son nuevas. Quién puede: operador, "
				+ "supervisor o administrador.")
	@FixedOrder
	@GetMapping
	PagedModel<NewsResponse> list(@AuthenticationPrincipal SignedInUser user,
			@RequestParam(required = false) Long networkId, @Valid PageQuery page) {
		return new PagedModel<>(news.list(user, networkId, page));
	}

	/** The notices up to that one stop being new for the whole company. */
	@Operation(summary = "Marcar como vistas",
			description = "Todo hasta lastSeenId queda visto. Quién puede: operador, supervisor o administrador.")
	@PutMapping("/seen")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void markSeen(@AuthenticationPrincipal SignedInUser user, @Valid @RequestBody SeenNewsRequest request) {
		news.markSeen(user, request);
	}

}
