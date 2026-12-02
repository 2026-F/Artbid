package com.artbid.artwork.controller;

import com.artbid.artist.domain.Artist;
import com.artbid.artist.repository.ArtistRepository;
import com.artbid.artwork.domain.Artwork;
import com.artbid.artwork.domain.ArtworkCategory;
import com.artbid.artwork.repository.ArtworkRepository;
import com.artbid.member.auth.JwtTokenProvider;
import com.artbid.member.domain.Member;
import com.artbid.member.domain.MemberRole;
import com.artbid.member.repository.MemberRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class ArtworkFavoritePostgresTest {

	private static final String LIST = "/api/favorites/me";
	private static final String DETAIL = "/api/favorites/{id}";

	@Autowired
	private MockMvc mvc;
	@Autowired
	private ArtworkRepository artworks;
	@Autowired
	private ArtistRepository artists;
	@Autowired
	private JwtTokenProvider tokens;
	@Autowired
	private MemberRepository members;

	@Test
	void concurrentRegistrationAndRepeatedRemovalKeepOnePrivateFavorite() throws Exception {
		Artist artist = artists.save(new Artist("전시 명판 작가", null, null, null, null));
		Artwork artwork = Artwork.builder().consignorId(1L).artistId(artist.getId())
				.title("관심 작품 테스트").category(ArtworkCategory.PAINTING).startPrice(1000L)
				.productionYear(2024).widthCm(25.5).heightCm(30.0).medium("종이에 수채")
				.build();
		artwork.approve();
		Long artworkId = artworks.save(artwork).getId();
		Long memberId = createMember();
		Long otherId = createMember();
		String member = bearer(memberId);
		String other = bearer(otherId);

		try {
			CountDownLatch start = new CountDownLatch(1);
			try (var executor = Executors.newFixedThreadPool(2)) {
				var first = executor.submit(() -> registerAfter(start, artworkId, member));
				var second = executor.submit(() -> registerAfter(start, artworkId, member));
				start.countDown();
				first.get(10, TimeUnit.SECONDS);
				second.get(10, TimeUnit.SECONDS);
			}

			mvc.perform(get(DETAIL, artworkId).header("Authorization", member))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.favorite").value(true));
			mvc.perform(get(LIST).header("Authorization", member))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.content[0].artworkId").value(artworkId))
					.andExpect(jsonPath("$.content[0].title").value("관심 작품 테스트"))
					.andExpect(jsonPath("$.content[0].artistName").value("전시 명판 작가"))
					.andExpect(jsonPath("$.content[0].productionYear").value(2024))
					.andExpect(jsonPath("$.content[0].widthCm").value(25.5))
					.andExpect(jsonPath("$.content[0].heightCm").value(30.0))
					.andExpect(jsonPath("$.content[0].depthCm").doesNotExist())
					.andExpect(jsonPath("$.content[0].medium").value("종이에 수채"))
					.andExpect(jsonPath("$.totalElements").value(1));
			mvc.perform(get(DETAIL, artworkId).header("Authorization", other))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.favorite").value(false));
			mvc.perform(delete(DETAIL, artworkId).header("Authorization", other)).andExpect(status().isNoContent());
			mvc.perform(get(LIST).header("Authorization", other)).andExpect(jsonPath("$.totalElements").value(0));
			mvc.perform(get(LIST).header("Authorization", member)).andExpect(jsonPath("$.totalElements").value(1));

			mvc.perform(delete(DETAIL, artworkId).header("Authorization", member)).andExpect(status().isNoContent());
			mvc.perform(delete(DETAIL, artworkId).header("Authorization", member)).andExpect(status().isNoContent());
			mvc.perform(get(LIST).header("Authorization", member)).andExpect(jsonPath("$.totalElements").value(0));
		} finally {
			mvc.perform(delete(DETAIL, artworkId).header("Authorization", member));
			artworks.deleteById(artworkId);
			artists.deleteById(artist.getId());
			members.deleteById(memberId);
			members.deleteById(otherId);
		}
	}

	@Test
	void requiresAuthenticationAndKeepsDeletionIdempotentForMissingArtworks() throws Exception {
		mvc.perform(get(LIST)).andExpect(status().isUnauthorized());
		mvc.perform(get(DETAIL, 1L)).andExpect(status().isUnauthorized());
		mvc.perform(put(DETAIL, 1L)).andExpect(status().isUnauthorized());
		mvc.perform(delete(DETAIL, 1L)).andExpect(status().isUnauthorized());

		Long memberId = createMember();
		try {
			String member = bearer(memberId);
			mvc.perform(get(DETAIL, Long.MAX_VALUE).header("Authorization", member)).andExpect(status().isNotFound());
			mvc.perform(put(DETAIL, Long.MAX_VALUE).header("Authorization", member)).andExpect(status().isNotFound());
			mvc.perform(delete(DETAIL, Long.MAX_VALUE).header("Authorization", member)).andExpect(status().isNoContent());
			mvc.perform(delete(DETAIL, Long.MAX_VALUE).header("Authorization", member)).andExpect(status().isNoContent());
		} finally {
			members.deleteById(memberId);
		}
	}

	@Test
	void rejectsUnpublishedArtworksAndHidesExistingFavoritesFromContentAndCount() throws Exception {
		Long memberId = createMember();
		String member = bearer(memberId);
		Long artistId = artists.save(new Artist("공개 상태 테스트 작가", null, null, null, null)).getId();
		Artwork older = Artwork.builder().consignorId(1L).artistId(artistId).title("먼저 등록한 작품")
				.category(ArtworkCategory.PAINTING).startPrice(1000L).build();
		Long olderId = artworks.save(older).getId();
		Artwork newer = Artwork.builder().consignorId(1L).artistId(artistId).title("나중에 등록한 작품")
				.category(ArtworkCategory.PAINTING).startPrice(1000L).build();
		newer.approve();
		Long newerId = artworks.save(newer).getId();

		try {
			mvc.perform(put(DETAIL, olderId).header("Authorization", member)).andExpect(status().isNotFound());
			older.approve();
			artworks.save(older);
			mvc.perform(put(DETAIL, newerId).header("Authorization", member)).andExpect(status().isNoContent());
			mvc.perform(put(DETAIL, olderId).header("Authorization", member)).andExpect(status().isNoContent());
			mvc.perform(get(LIST).param("size", "1").header("Authorization", member))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.content[0].artworkId").value(olderId))
					.andExpect(jsonPath("$.totalElements").value(2));

			older.unpublish();
			artworks.save(older);
			mvc.perform(put(DETAIL, olderId).header("Authorization", member)).andExpect(status().isNotFound());
			mvc.perform(get(LIST).param("size", "1").header("Authorization", member))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.content[0].artworkId").value(newerId))
					.andExpect(jsonPath("$.totalElements").value(1));
			mvc.perform(delete(DETAIL, olderId).header("Authorization", member)).andExpect(status().isNoContent());
		} finally {
			mvc.perform(delete(DETAIL, olderId).header("Authorization", member));
			mvc.perform(delete(DETAIL, newerId).header("Authorization", member));
			artworks.deleteById(olderId);
			artworks.deleteById(newerId);
			artists.deleteById(artistId);
			members.deleteById(memberId);
		}
	}

	@Test
	void rejectsValidTokenWhenMemberNoLongerExists() throws Exception {
		Long memberId = createMember();
		String member = bearer(memberId);
		members.deleteById(memberId);
		Long artistId = artists.save(new Artist("인증 테스트 작가", null, null, null, null)).getId();
		Artwork artwork = Artwork.builder().consignorId(1L).artistId(artistId).title("공개 작품")
				.category(ArtworkCategory.PAINTING).startPrice(1000L).build();
		artwork.approve();
		Long artworkId = artworks.save(artwork).getId();

		try {
			mvc.perform(get(LIST).header("Authorization", member)).andExpect(status().isUnauthorized());
			mvc.perform(get(DETAIL, artworkId).header("Authorization", member)).andExpect(status().isUnauthorized());
			mvc.perform(put(DETAIL, artworkId).header("Authorization", member)).andExpect(status().isUnauthorized());
			mvc.perform(delete(DETAIL, artworkId).header("Authorization", member)).andExpect(status().isUnauthorized());
		} finally {
			artworks.deleteById(artworkId);
			artists.deleteById(artistId);
		}
	}

	private Long createMember() {
		String email = UUID.randomUUID() + "@example.test";
		return members.save(Member.signUp(email, "test-password-hash", "관심 작품 테스트 회원", MemberRole.BIDDER)).getId();
	}

	private Void registerAfter(CountDownLatch start, Long artworkId, String token) throws Exception {
		start.await();
		mvc.perform(put(DETAIL, artworkId).header("Authorization", token)).andExpect(status().isNoContent());
		return null;
	}

	private String bearer(long memberId) {
		return "Bearer " + tokens.generateToken(memberId, MemberRole.BIDDER);
	}
}
