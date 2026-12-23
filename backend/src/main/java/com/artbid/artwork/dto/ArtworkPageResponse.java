package com.artbid.artwork.dto;

import com.artbid.artwork.domain.Artwork;
import com.artbid.auction.domain.AuctionStatus;
import com.fasterxml.jackson.annotation.JsonInclude;
import org.springframework.data.domain.Page;

import java.util.List;
import java.util.Map;
import java.util.Set;

public record ArtworkPageResponse(List<ArtworkSummaryResponse> content, int page, int size, long totalElements,
								  int totalPages,
								  @JsonInclude(JsonInclude.Include.NON_NULL) Set<AuctionStatus> auctionStatuses) {

	public ArtworkPageResponse(List<ArtworkSummaryResponse> content, int page, int size, long totalElements,
							   int totalPages) {
		this(content, page, size, totalElements, totalPages, null);
	}

	/** 필터가 실제로 적용됐음을 프론트에서 확인할 수 있게 한다. */
	public ArtworkPageResponse withAuctionStatuses(Set<AuctionStatus> statuses) {
		return new ArtworkPageResponse(content, page, size, totalElements, totalPages, Set.copyOf(statuses));
	}

	public static ArtworkPageResponse of(Page<Artwork> page, Map<Long, String> artistNames,
										 Map<Long, Long> auctionIds, Map<Long, java.util.List<com.artbid.media.domain.ArtworkMedia>> media) {
		List<ArtworkSummaryResponse> content = page.getContent().stream()
				.map(artwork -> ArtworkSummaryResponse.of(artwork,
						// 작가가 없는 예전 작품은 이름을 null로 둔다.
						// 페이지의 작품이 모두 작가 없으면 artistNames가 Map.of()인데, Map.of()는 get(null)에서 NPE를 던진다.
						artwork.getArtistId() == null ? null : artistNames.get(artwork.getArtistId()),
						auctionIds.get(artwork.getId()),
						ArtworkImages.primary(artwork, media.getOrDefault(artwork.getId(), List.of()))))
				.toList();
		return new ArtworkPageResponse(content, page.getNumber(), page.getSize(), page.getTotalElements(),
				page.getTotalPages());
	}
}