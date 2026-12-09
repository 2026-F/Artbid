package com.artbid.artwork.controller;

import com.artbid.artwork.service.ArtworkFavoriteService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;

import static com.artbid.artwork.controller.ArtworkPrincipal.requireMemberId;

@RestController
@RequestMapping("/api/favorites")
@RequiredArgsConstructor
public class ArtworkFavoriteController {

	private final ArtworkFavoriteService favoriteService;

	@GetMapping("/me")
	public ResponseEntity<ArtworkFavoriteService.FavoritePage> list(@RequestParam(defaultValue = "0") int page,
			@RequestParam(defaultValue = "20") int size, Principal principal) {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore())
				.body(favoriteService.list(requireMemberId(principal),
						PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 100))));
	}

	@GetMapping("/{artworkId}")
	public ResponseEntity<FavoriteStatus> status(@PathVariable Long artworkId, Principal principal) {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore())
				.body(new FavoriteStatus(favoriteService.contains(requireMemberId(principal), artworkId)));
	}

	@PutMapping("/{artworkId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void add(@PathVariable Long artworkId, Principal principal) {
		favoriteService.add(requireMemberId(principal), artworkId);
	}

	@DeleteMapping("/{artworkId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void remove(@PathVariable Long artworkId, Principal principal) {
		favoriteService.remove(requireMemberId(principal), artworkId);
	}

	public record FavoriteStatus(boolean favorite) {
	}
}
