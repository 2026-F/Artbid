package com.artbid.artwork.service;

import com.artbid.artwork.domain.ArtworkStatus;
import com.artbid.artwork.dto.FavoriteArtworkResponse;
import com.artbid.artwork.exception.ArtworkAuthRequiredException;
import com.artbid.artwork.exception.ArtworkNotFoundException;
import com.artbid.artwork.repository.ArtworkFavoriteRepository;
import com.artbid.artwork.repository.ArtworkRepository;
import com.artbid.member.repository.MemberRepository;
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
	private final MemberRepository memberRepository;

	@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
	public FavoritePage list(Long memberId, Pageable pageable) {
		requireMember(memberId);
		Page<FavoriteArtworkResponse> page = favoriteRepository.findFavoriteArtworks(memberId, ArtworkStatus.PUBLIC, pageable);
		return new FavoritePage(page.getContent(), page.getNumber(), page.getSize(),
				page.getTotalElements(), page.getTotalPages());
	}

	@Transactional(readOnly = true)
	public boolean contains(Long memberId, Long artworkId) {
		requireMember(memberId);
		requireArtwork(artworkId);
		return favoriteRepository.existsByMemberIdAndArtwork_Id(memberId, artworkId);
	}

	@Transactional
	public void add(Long memberId, Long artworkId) {
		requireMember(memberId);
		if (!artworkRepository.existsByIdAndStatusIn(artworkId, ArtworkStatus.PUBLIC)) {
			throw new ArtworkNotFoundException(artworkId);
		}
		favoriteRepository.addFavorite(memberId, artworkId);
	}

	@Transactional
	public void remove(Long memberId, Long artworkId) {
		requireMember(memberId);
		favoriteRepository.removeFavorite(memberId, artworkId);
	}

	private void requireMember(Long memberId) {
		if (!memberRepository.existsById(memberId)) {
			throw new ArtworkAuthRequiredException();
		}
	}

	private void requireArtwork(Long artworkId) {
		if (!artworkRepository.existsById(artworkId)) {
			throw new ArtworkNotFoundException(artworkId);
		}
	}

	public record FavoritePage(List<FavoriteArtworkResponse> content, int page, int size, long totalElements, int totalPages) {
	}
}
