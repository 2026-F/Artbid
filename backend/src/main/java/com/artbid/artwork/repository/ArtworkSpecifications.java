package com.artbid.artwork.repository;

import com.artbid.artist.domain.Artist;
import com.artbid.artwork.domain.Artwork;
import com.artbid.auction.domain.Auction;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.springframework.data.jpa.domain.Specification;

import java.util.ArrayList;
import java.util.List;

public final class ArtworkSpecifications {

	private static final char LIKE_ESCAPE = '\\';

	private ArtworkSpecifications() {
	}

	public static Specification<Artwork> matches(ArtworkSearchCondition condition) {
		return (root, query, cb) -> {
			List<Predicate> predicates = new ArrayList<>();

			if (condition.statuses() != null && !condition.statuses().isEmpty()) {
				predicates.add(root.get("status").in(condition.statuses()));
			}
			if (condition.artistId() != null) {
				predicates.add(cb.equal(root.get("artistId"), condition.artistId()));
			}
			if (condition.category() != null) {
				predicates.add(cb.equal(root.get("category"), condition.category()));
			}
			if (condition.minPrice() != null) {
				predicates.add(cb.greaterThanOrEqualTo(root.<Long>get("startPrice"), condition.minPrice()));
			}
			if (condition.maxPrice() != null) {
				predicates.add(cb.lessThanOrEqualTo(root.<Long>get("startPrice"), condition.maxPrice()));
			}
			if (condition.auctionStatuses() != null && !condition.auctionStatuses().isEmpty()) {
				// 목록에 내려가는 auctionId와 같은 기준(작품별 가장 큰 경매 ID)을
				// 사용한다. 재경매 이전의 마감 상태가 최신 경매 필터에 섞이지 않게 한다.
				Subquery<Long> matching = query.subquery(Long.class);
				Root<Auction> auction = matching.from(Auction.class);
				Subquery<Long> latestId = matching.subquery(Long.class);
				Root<Auction> latest = latestId.from(Auction.class);
				latestId.select(cb.max(latest.<Long>get("id")))
						.where(cb.equal(latest.get("artworkId"), auction.get("artworkId")));

				matching.select(auction.get("id")).where(
						cb.equal(auction.get("artworkId"), root.get("id")),
						cb.equal(auction.get("id"), latestId),
						auction.get("status").in(condition.auctionStatuses()));
				predicates.add(cb.exists(matching));
			}
			if (condition.keyword() != null && !condition.keyword().isBlank()) {
				String pattern = "%" + escapeLike(condition.keyword().trim().toLowerCase()) + "%";

				// Artwork는 artistId만 들고 있으므로 작가 이름 검색은 서브쿼리로 처리
				Subquery<Long> artistIds = query.subquery(Long.class);
				Root<Artist> artist = artistIds.from(Artist.class);
				artistIds.select(artist.get("id"))
						.where(cb.like(cb.lower(artist.<String>get("name")), pattern, LIKE_ESCAPE));

				predicates.add(cb.or(
						cb.like(cb.lower(root.<String>get("title")), pattern, LIKE_ESCAPE),
						root.get("artistId").in(artistIds)));
			}

			return cb.and(predicates.toArray(new Predicate[0]));
		};
	}

	// 검색어에 들어온 %, _ 가 와일드카드로 동작하지 않도록 이스케이프
	private static String escapeLike(String keyword) {
		return keyword.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
	}
}
