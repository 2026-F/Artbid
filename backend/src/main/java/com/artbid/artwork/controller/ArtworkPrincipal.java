package com.artbid.artwork.controller;

import com.artbid.artwork.exception.ArtworkAuthRequiredException;

import java.security.Principal;

final class ArtworkPrincipal {

	private ArtworkPrincipal() {
	}

	static Long requireMemberId(Principal principal) {
		if (principal != null) {
			try {
				long id = Long.parseLong(principal.getName());
				if (id > 0) return id;
			} catch (NumberFormatException ignored) {
				// 숫자형 회원 ID가 없으면 인증 필요 응답으로 처리한다.
			}
		}
		throw new ArtworkAuthRequiredException();
	}
}
