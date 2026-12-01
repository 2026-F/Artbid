package com.artbid.artwork.controller;

import com.artbid.artist.domain.Artist;
import com.artbid.artist.repository.ArtistRepository;
import com.artbid.artwork.domain.Artwork;
import com.artbid.artwork.domain.ArtworkCategory;
import com.artbid.artwork.repository.ArtworkRepository;
import com.artbid.member.auth.JwtTokenProvider;
import com.artbid.member.domain.MemberRole;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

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

	@Test
	void concurrentRegistrationAndRepeatedRemovalKeepOnePrivateFavorite() throws Exception {
		Artist artist = artists.save(new Artist("전시 명판 작가", null, null, null, null));
		Long artworkId = artworks.save(Artwork.builder().consignorId(1L).artistId(artist.getId())
				.title("관심 작품 테스트").category(ArtworkCategory.PAINTING).startPrice(1000L)
				.productionYear(2024).widthCm(25.5).heightCm(30.0).medium("종이에 수채")
				.build()).getId();
		String member = bearer(74101L);
		String other = bearer(74102L);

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
		}
	}

	@Test
	void rejectsMissingAuthenticationAndMissingArtworks() throws Exception {
		mvc.perform(get(LIST)).andExpect(status().isUnauthorized());
		mvc.perform(get(DETAIL, 1L)).andExpect(status().isUnauthorized());
		mvc.perform(put(DETAIL, 1L)).andExpect(status().isUnauthorized());
		mvc.perform(delete(DETAIL, 1L)).andExpect(status().isUnauthorized());

		String member = bearer(74101L);
		mvc.perform(get(DETAIL, Long.MAX_VALUE).header("Authorization", member)).andExpect(status().isNotFound());
		mvc.perform(put(DETAIL, Long.MAX_VALUE).header("Authorization", member)).andExpect(status().isNotFound());
		mvc.perform(delete(DETAIL, Long.MAX_VALUE).header("Authorization", member)).andExpect(status().isNotFound());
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
