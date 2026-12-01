package com.artbid.artwork.service;

import com.artbid.artwork.dto.FavoriteArtworkResponse;
import com.artbid.artwork.exception.ArtworkNotFoundException;
import com.artbid.artwork.repository.ArtworkFavoriteRepository;
import com.artbid.artwork.repository.ArtworkRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class ArtworkFavoriteService {

	private final ArtworkFavoriteRepository favoriteRepository;
	private final ArtworkRepository artworkRepository;

	@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
	public FavoritePage list(Long memberId, Pageable pageable) {
		Page<FavoriteArtworkResponse> page = favoriteRepository.findFavoriteArtworks(memberId, pageable);
		return new FavoritePage(page.getContent(), page.getNumber(), page.getSize(),
				page.getTotalElements(), page.getTotalPages());
	}

	@Transactional(readOnly = true)
	public boolean contains(Long memberId, Long artworkId) {
		requireArtwork(artworkId);
		return favoriteRepository.existsByMemberIdAndArtwork_Id(memberId, artworkId);
	}

	@Transactional
	public void add(Long memberId, Long artworkId) {
		requireArtwork(artworkId);
		favoriteRepository.addFavorite(memberId, artworkId);
	}

	@Transactional
	public void remove(Long memberId, Long artworkId) {
		requireArtwork(artworkId);
		favoriteRepository.removeFavorite(memberId, artworkId);
	}

	private void requireArtwork(Long artworkId) {
		if (!artworkRepository.existsById(artworkId)) {
			throw new ArtworkNotFoundException(artworkId);
		}
	}

	public record FavoritePage(List<FavoriteArtworkResponse> content, int page, int size, long totalElements, int totalPages) {
	}
}
