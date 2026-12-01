package com.artbid.artwork.domain;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "artwork_favorite", uniqueConstraints = @UniqueConstraint(
		name = "uk_artwork_favorite_member_artwork", columnNames = {"member_id", "artwork_id"}))
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ArtworkFavorite {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "member_id", nullable = false)
	private Long memberId;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "artwork_id", nullable = false)
	private Artwork artwork;
}
