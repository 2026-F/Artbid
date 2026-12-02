package com.artbid.artwork.repository;

import com.artbid.artwork.domain.ArtworkFavorite;
import com.artbid.artwork.domain.ArtworkStatus;
import com.artbid.artwork.dto.FavoriteArtworkResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Set;

public interface ArtworkFavoriteRepository extends JpaRepository<ArtworkFavorite, Long> {

	@Query(value = """
			select new com.artbid.artwork.dto.FavoriteArtworkResponse(
				artwork.id, artwork.title, artwork.imageUrl, artist.name, artwork.productionYear,
				artwork.widthCm, artwork.heightCm, artwork.depthCm, artwork.medium)
			from ArtworkFavorite f
			join f.artwork artwork
			left join Artist artist on artist.id = artwork.artistId
			where f.memberId = :memberId and artwork.status in :statuses
			order by f.id desc
			""", countQuery = """
			select count(f) from ArtworkFavorite f
			join f.artwork artwork
			where f.memberId = :memberId and artwork.status in :statuses
			""")
	Page<FavoriteArtworkResponse> findFavoriteArtworks(@Param("memberId") Long memberId,
			@Param("statuses") Set<ArtworkStatus> statuses, Pageable pageable);

	boolean existsByMemberIdAndArtwork_Id(Long memberId, Long artworkId);

	@Modifying
	@Query(value = """
			insert into artwork_favorite (member_id, artwork_id) values (:memberId, :artworkId)
			on conflict (member_id, artwork_id) do nothing
			""", nativeQuery = true)
	void addFavorite(@Param("memberId") Long memberId, @Param("artworkId") Long artworkId);

	@Modifying
	@Query("delete from ArtworkFavorite f where f.memberId = :memberId and f.artwork.id = :artworkId")
	void removeFavorite(@Param("memberId") Long memberId, @Param("artworkId") Long artworkId);
}
