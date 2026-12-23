package com.artbid.artwork.controller;

import com.artbid.artist.domain.Artist;
import com.artbid.artist.repository.ArtistRepository;
import com.artbid.artwork.domain.Artwork;
import com.artbid.artwork.domain.ArtworkCategory;
import com.artbid.artwork.repository.ArtworkRepository;
import com.artbid.auction.domain.Auction;
import com.artbid.auction.domain.AuctionStatus;
import com.artbid.auction.repository.AuctionRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.UUID;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ArtworkAuctionFilterPostgresTest {
    @Autowired MockMvc mvc;
    @Autowired ArtworkRepository artworks;
    @Autowired ArtistRepository artists;
    @Autowired AuctionRepository auctions;

    @Test
    void 최신_경매_상태로_전체_필터를_적용한_다음_페이지를_나눈다() throws Exception {
        String keyword = "filter-" + UUID.randomUUID();
        Long artistId = artists.save(new Artist(keyword, null, null, null, null)).getId();
        Long ongoing = artwork(artistId, keyword + "-진행", true);
        Long ongoingAuction = auction(ongoing, AuctionStatus.ONGOING);
        Long extended = artwork(artistId, keyword + "-연장", true);
        auction(extended, AuctionStatus.CLOSED);
        Long latest = auction(extended, AuctionStatus.EXTENDED);
        Long reopened = artwork(artistId, keyword + "-재경매", true);
        auction(reopened, AuctionStatus.CLOSED);
        auction(reopened, AuctionStatus.PREVIEW);
        Long closed = artwork(artistId, keyword + "-마감", true);
        Long closedAuction = auction(closed, AuctionStatus.CLOSED);
        artwork(artistId, keyword + "-경매없음", true);
        Long privateArtwork = artwork(artistId, keyword + "-미공개", false);
        auction(privateArtwork, AuctionStatus.ONGOING);

        mvc.perform(get("/api/artworks").param("keyword", keyword)
                    .param("auctionStatus", "ONGOING,EXTENDED").param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.auctionStatuses", containsInAnyOrder("ONGOING", "EXTENDED")))
                .andExpect(jsonPath("$.content[0].auctionId").value(latest));
        mvc.perform(get("/api/artworks").param("keyword", keyword)
                    .param("auctionStatus", "ONGOING,EXTENDED").param("size", "1").param("page", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].auctionId").value(ongoingAuction))
                .andExpect(jsonPath("$.totalElements").value(2));

        mvc.perform(get("/api/artworks").param("keyword", keyword).param("auctionStatus", "CLOSED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].auctionId").value(closedAuction));
        mvc.perform(get("/api/artworks").param("keyword", keyword).param("auctionStatus", "SCHEDULED,PREVIEW"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(reopened));

        // 필터 없는 기존 목록에서는 경매 없는 공개 작품도 유지한다.
        mvc.perform(get("/api/artworks").param("keyword", keyword))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(5))
                .andExpect(jsonPath("$.auctionStatuses").doesNotExist());
        mvc.perform(get("/api/artworks").param("keyword", keyword).param("auctionStatus", "SCHEDULED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0))
                .andExpect(jsonPath("$.totalPages").value(0))
                .andExpect(jsonPath("$.auctionStatuses[0]").value("SCHEDULED"));
        mvc.perform(get("/api/artworks").param("auctionStatus", "INVALID"))
                .andExpect(status().isBadRequest());
    }

    private Long artwork(Long artistId, String title, boolean publicArtwork) {
        Artwork artwork = Artwork.builder().consignorId(1L).artistId(artistId)
                .title(title).category(ArtworkCategory.PAINTING).startPrice(100000L).build();
        if (publicArtwork) artwork.approve();
        return artworks.save(artwork).getId();
    }

    private Long auction(Long artworkId, AuctionStatus status) {
        LocalDateTime now = LocalDateTime.now();
        Auction auction = Auction.create(artworkId, 100000L, 10000L,
                now.minusHours(2), now.minusHours(1), now.plusDays(1), now);
        auction.overrideStatus(status);
        return auctions.save(auction).getId();
    }
}
