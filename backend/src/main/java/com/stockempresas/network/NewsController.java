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

import com.stockempresas.account.SignedInUser;
import com.stockempresas.shared.PageQuery;

/** What changed in what the suppliers of the company of the session offer. */
@RestController
@RequestMapping("/api/v1/news")
class NewsController {

	private final NewsService news;

	NewsController(NewsService news) {
		this.news = news;
	}

	@GetMapping
	PagedModel<NewsResponse> list(@AuthenticationPrincipal SignedInUser user,
			@RequestParam(required = false) Long networkId, @Valid PageQuery page) {
		return new PagedModel<>(news.list(user, networkId, page));
	}

	@PutMapping("/seen")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void markSeen(@AuthenticationPrincipal SignedInUser user, @Valid @RequestBody SeenNewsRequest request) {
		news.markSeen(user, request);
	}

}
