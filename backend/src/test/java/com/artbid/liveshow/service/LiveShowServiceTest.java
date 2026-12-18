package com.artbid.liveshow.service;

import com.artbid.artist.domain.Artist;
import com.artbid.artist.repository.ArtistRepository;
import com.artbid.artwork.domain.Artwork;
import com.artbid.artwork.domain.ArtworkCategory;
import com.artbid.artwork.repository.ArtworkRepository;
import com.artbid.auction.domain.Auction;
import com.artbid.auction.domain.AuctionStatus;
import com.artbid.auction.live.AuctionLiveChangedEvent;
import com.artbid.auction.repository.AuctionRepository;
import com.artbid.infra.streaming.IvsStageClient;
import com.artbid.liveshow.domain.LiveShow;
import com.artbid.liveshow.domain.LiveShowLot;
import com.artbid.liveshow.domain.LiveShowStatus;
import com.artbid.liveshow.domain.LotStatus;
import com.artbid.liveshow.dto.LiveShowDtos.CreateRequest;
import com.artbid.liveshow.dto.LiveShowDtos.DetailResponse;
import com.artbid.liveshow.dto.LiveShowDtos.LotRequest;
import com.artbid.liveshow.dto.LiveShowDtos.LotResponse;
import com.artbid.liveshow.dto.LiveShowDtos.ShowStateResponse;
import com.artbid.liveshow.realtime.LiveShowStateChangedEvent;
import com.artbid.liveshow.exception.LiveShowAccessDeniedException;
import com.artbid.liveshow.exception.LiveShowConflictException;
import com.artbid.liveshow.repository.LiveShowLotRepository;
import com.artbid.liveshow.repository.LiveShowRepository;
import com.artbid.liveshow.repository.OrphanedLiveShowStageRepository;
import com.artbid.member.domain.MemberRole;
import com.artbid.member.repository.MemberRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.mockito.InOrder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionSystemException;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.*;

class LiveShowServiceTest {

	private static final Long HOST_ID = 100L;
	private static final Long OTHER_ID = 200L;
	private static final Long SHOW_ID = 1L;
	private static final Instant FIRST_CHECK = Instant.parse("2026-12-04T04:00:00Z");
	private static final Duration RECONNECT_GRACE = Duration.ofMinutes(2);
	private static final Duration MAX_OBSERVATION_GAP = Duration.ofSeconds(45);

	private LiveShowRepository showRepository;
	private LiveShowLotRepository lotRepository;
	private AuctionRepository auctionRepository;
	private ArtworkRepository artworkRepository;
	private IvsStageClient ivsStageClient;
	private ApplicationEventPublisher eventPublisher;
	private PlatformTransactionManager transactionManager;
	private ArtistRepository artistRepository;
	private LiveShowService service;

	private final Map<Long, Auction> auctions = new java.util.HashMap<>();
	private final Map<Long, Artwork> artworks = new java.util.HashMap<>();

	@BeforeEach
	void setUp() {
		showRepository = mock(LiveShowRepository.class);
		lotRepository = mock(LiveShowLotRepository.class);
		auctionRepository = mock(AuctionRepository.class);
		artworkRepository = mock(ArtworkRepository.class);
		MemberRepository memberRepository = mock(MemberRepository.class);
		ivsStageClient = mock(IvsStageClient.class);
		eventPublisher = mock(ApplicationEventPublisher.class);
		transactionManager = mock(PlatformTransactionManager.class);
		artistRepository = mock(ArtistRepository.class);
		Artist artist = new Artist("김작가", null, null, null, null);
		ReflectionTestUtils.setField(artist, "id", 2L);
		when(artistRepository.findAllById(anyCollection())).thenReturn(List.of(artist));
		service = new LiveShowService(showRepository, lotRepository, auctionRepository, artworkRepository,
				memberRepository, ivsStageClient, eventPublisher, transactionManager, artistRepository,
				mock(OrphanedLiveShowStageRepository.class));

		when(auctionRepository.findAllById(anyCollection())).thenAnswer(invocation -> select(auctions, invocation.getArgument(0)));
		when(artworkRepository.findAllById(anyCollection())).thenAnswer(invocation -> select(artworks, invocation.getArgument(0)));
		when(auctionRepository.findById(any())).thenAnswer(invocation -> Optional.ofNullable(auctions.get(invocation.<Long>getArgument(0))));
		when(auctionRepository.findByIdForUpdate(any())).thenAnswer(invocation -> Optional.ofNullable(auctions.get(invocation.<Long>getArgument(0))));
		when(artworkRepository.findById(any())).thenAnswer(invocation -> Optional.ofNullable(artworks.get(invocation.<Long>getArgument(0))));
		when(memberRepository.findAllById(anyCollection())).thenReturn(List.of());
		when(showRepository.save(any(LiveShow.class))).thenAnswer(invocation -> {
			LiveShow show = invocation.getArgument(0);
			ReflectionTestUtils.setField(show, "id", SHOW_ID);
			return show;
		});
		when(lotRepository.saveAllAndFlush(anyList())).thenAnswer(invocation -> invocation.getArgument(0));
	}

	private static <T> List<T> select(Map<Long, T> source, Collection<Long> ids) {
		List<T> result = new ArrayList<>();
		ids.forEach(id -> {
			if (source.containsKey(id)) {
				result.add(source.get(id));
			}
		});
		return result;
	}

	/** 위탁자 consignorId의 작품과 시작 전(PREVIEW) 경매를 만든다. */
	private Auction auction(Long auctionId, Long consignorId) {
		Long artworkId = auctionId * 10;
		Artwork artwork = Artwork.builder().consignorId(consignorId).artistId(2L).title("작품" + auctionId)
				.category(ArtworkCategory.PAINTING).startPrice(100_000L).productionYear(2024).build();
		ReflectionTestUtils.setField(artwork, "id", artworkId);
		artworks.put(artworkId, artwork);

		LocalDateTime now = LocalDateTime.now();
		Auction auction = Auction.create(artworkId, 100_000L, 10_000L, now.minusHours(1), now.plusDays(1),
				now.plusDays(2), now);
		ReflectionTestUtils.setField(auction, "id", auctionId);
		auctions.put(auctionId, auction);
		return auction;
	}

	private CreateRequest request(Long... auctionIds) {
		List<LotRequest> lots = java.util.Arrays.stream(auctionIds).map(id -> new LotRequest(id, 5)).toList();
		return new CreateRequest("올해의작가특별전", null, null, lots);
	}

	private LiveShow liveShow(LiveShowStatus status) {
		LiveShow show = LiveShow.create(HOST_ID, "올해의작가특별전", null, null, LocalDateTime.now());
		ReflectionTestUtils.setField(show, "id", SHOW_ID);
		if (status != LiveShowStatus.SCHEDULED) {
			show.start("arn:stage", LocalDateTime.now());
		}
		when(showRepository.findById(SHOW_ID)).thenReturn(Optional.of(show));
		when(showRepository.findByIdForUpdate(SHOW_ID)).thenReturn(Optional.of(show));
		return show;
	}

	private List<LiveShowLot> lots(Long... auctionIds) {
		List<LiveShowLot> lots = new ArrayList<>();
		for (int i = 0; i < auctionIds.length; i++) {
			LiveShowLot lot = LiveShowLot.of(SHOW_ID, auctionIds[i], i + 1, 5);
			ReflectionTestUtils.setField(lot, "id", (long) (i + 1));
			lots.add(lot);
		}
		when(lotRepository.findByShowIdOrderByLotNo(SHOW_ID)).thenReturn(lots);
		return lots;
	}

	// ---- 편성 ----

	@Test
	void 위탁자가_자기_작품의_시작_전_경매로_라이브를_편성한다() {
		auction(1L, HOST_ID);
		auction(2L, HOST_ID);

		DetailResponse response = service.create(HOST_ID, MemberRole.CONSIGNOR, request(1L, 2L));

		assertThat(response.status()).isEqualTo(LiveShowStatus.SCHEDULED);
		assertThat(response.lots()).extracting(lot -> lot.auctionId()).containsExactly(1L, 2L);
		assertThat(response.lots()).extracting(lot -> lot.status()).containsOnly(LotStatus.WAITING);
	}

	@Test
	void 위탁자가_아니면_편성할_수_없다() {
		auction(1L, HOST_ID);

		assertThatThrownBy(() -> service.create(HOST_ID, MemberRole.BIDDER, request(1L)))
				.isInstanceOf(LiveShowAccessDeniedException.class);
		assertThatThrownBy(() -> service.create(HOST_ID, null, request(1L)))
				.isInstanceOf(LiveShowAccessDeniedException.class);
		verify(showRepository, never()).save(any());
	}

	@Test
	void 남의_작품_경매는_편성할_수_없다() {
		auction(1L, HOST_ID);
		auction(2L, OTHER_ID);

		assertThatThrownBy(() -> service.create(HOST_ID, MemberRole.CONSIGNOR, request(1L, 2L)))
				.isInstanceOf(LiveShowAccessDeniedException.class);
		verify(showRepository, never()).save(any());
	}

	@Test
	void 이미_시작한_경매는_편성할_수_없다() {
		auction(1L, HOST_ID).overrideStatus(AuctionStatus.ONGOING);

		assertThatThrownBy(() -> service.create(HOST_ID, MemberRole.CONSIGNOR, request(1L)))
				.isInstanceOf(LiveShowConflictException.class);
	}

	@Test
	void 다른_라이브에_들어_있는_경매는_편성할_수_없다() {
		auction(1L, HOST_ID);
		when(lotRepository.existsByAuctionIdIn(anyCollection())).thenReturn(true);

		assertThatThrownBy(() -> service.create(HOST_ID, MemberRole.CONSIGNOR, request(1L)))
				.isInstanceOf(LiveShowConflictException.class);
		verify(showRepository, never()).save(any());
	}

	@Test
	void 잘못된_편성_입력은_거절한다() {
		auction(1L, HOST_ID);

		assertThatThrownBy(() -> service.create(HOST_ID, MemberRole.CONSIGNOR, request()))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> service.create(HOST_ID, MemberRole.CONSIGNOR, request(1L, 1L)))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> service.create(HOST_ID, MemberRole.CONSIGNOR,
				new CreateRequest("제목", null, null, List.of(new LotRequest(1L, 61)))))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> service.create(HOST_ID, MemberRole.CONSIGNOR,
				new CreateRequest(" ", null, null, List.of(new LotRequest(1L, 5)))))
				.isInstanceOf(IllegalArgumentException.class);
	}

	// ---- 시작, 다음 작품, 종료 ----

	@Test
	void 진행자가_아니면_시작하거나_넘기거나_끝낼_수_없다() {
		liveShow(LiveShowStatus.LIVE);

		assertThatThrownBy(() -> service.start(SHOW_ID, OTHER_ID)).isInstanceOf(LiveShowAccessDeniedException.class);
		assertThatThrownBy(() -> service.openNextLot(SHOW_ID, OTHER_ID)).isInstanceOf(LiveShowAccessDeniedException.class);
		assertThatThrownBy(() -> service.end(SHOW_ID, OTHER_ID)).isInstanceOf(LiveShowAccessDeniedException.class);
		verifyNoInteractions(ivsStageClient);
	}

	@Test
	void 진행자가_시작하면_스테이지를_만들고_작품은_아직_열지_않는다() {
		LiveShow show = liveShow(LiveShowStatus.SCHEDULED);
		auction(1L, HOST_ID);
		lots(1L);
		when(ivsStageClient.createShowStage(SHOW_ID)).thenReturn("arn:stage");

		service.start(SHOW_ID, HOST_ID);

		assertThat(show.getStatus()).isEqualTo(LiveShowStatus.LIVE);
		assertThat(auctions.get(1L).getStatus()).isEqualTo(AuctionStatus.PREVIEW);
	}

	// ---- 진행자당 방송 중 라이브 1개 ----

	private LiveShow otherLiveShowOfHost() {
		LiveShow other = LiveShow.create(HOST_ID, "먼저 시작한 라이브", null, null, LocalDateTime.now());
		ReflectionTestUtils.setField(other, "id", 2L);
		other.start("arn:first", LocalDateTime.now());
		return other;
	}

	@Test
	void 방송_중인_라이브가_있으면_새_라이브를_편성할_수_없다() {
		auction(1L, HOST_ID);
		when(showRepository.existsByHostIdAndStatus(HOST_ID, LiveShowStatus.LIVE)).thenReturn(true);

		assertThatThrownBy(() -> service.create(HOST_ID, MemberRole.CONSIGNOR, request(1L)))
				.isInstanceOf(LiveShowConflictException.class);
		verify(showRepository, never()).save(any());
	}

	@Test
	void 다른_진행자의_방송은_편성을_막지_않는다() {
		auction(1L, HOST_ID);
		when(showRepository.existsByHostIdAndStatus(OTHER_ID, LiveShowStatus.LIVE)).thenReturn(true);

		DetailResponse response = service.create(HOST_ID, MemberRole.CONSIGNOR, request(1L));

		assertThat(response.status()).isEqualTo(LiveShowStatus.SCHEDULED);
	}

	@Test
	void 방송_중인_라이브가_있으면_다른_라이브를_시작하지_않고_스테이지도_만들지_않는다() {
		LiveShow show = liveShow(LiveShowStatus.SCHEDULED);
		when(showRepository.existsByHostIdAndStatus(HOST_ID, LiveShowStatus.LIVE)).thenReturn(true);

		assertThatThrownBy(() -> service.start(SHOW_ID, HOST_ID)).isInstanceOf(LiveShowConflictException.class);

		assertThat(show.getStatus()).isEqualTo(LiveShowStatus.SCHEDULED);
		verifyNoInteractions(ivsStageClient, transactionManager);
	}

	@Test
	void 스테이지를_만드는_사이_같은_진행자의_다른_라이브가_시작되면_거절하고_스테이지를_지운다() {
		LiveShow show = liveShow(LiveShowStatus.SCHEDULED);
		lots();
		when(ivsStageClient.createShowStage(SHOW_ID)).thenReturn("arn:mine");
		when(showRepository.findByHostIdAndStatusInForUpdate(eq(HOST_ID), anyCollection()))
				.thenReturn(List.of(show, otherLiveShowOfHost()));

		assertThatThrownBy(() -> service.start(SHOW_ID, HOST_ID)).isInstanceOf(LiveShowConflictException.class);

		assertThat(show.getStatus()).isEqualTo(LiveShowStatus.SCHEDULED);
		verify(ivsStageClient).deleteStageIfExists("arn:mine");
		verify(transactionManager).rollback(any());
	}

	@Test
	void 시작은_진행자의_라이브를_잠근_뒤_대상_라이브를_확인한다() {
		LiveShow show = liveShow(LiveShowStatus.SCHEDULED);
		lots();
		when(ivsStageClient.createShowStage(SHOW_ID)).thenReturn("arn:stage");
		when(showRepository.findByHostIdAndStatusInForUpdate(eq(HOST_ID), anyCollection())).thenReturn(List.of(show));

		service.start(SHOW_ID, HOST_ID);

		InOrder order = inOrder(showRepository);
		order.verify(showRepository).findByHostIdAndStatusInForUpdate(eq(HOST_ID),
				argThat(statuses -> statuses.containsAll(List.of(LiveShowStatus.SCHEDULED, LiveShowStatus.LIVE))));
		order.verify(showRepository).findByIdForUpdate(SHOW_ID);
		assertThat(show.getStatus()).isEqualTo(LiveShowStatus.LIVE);
	}

	@Test
	void 다음_작품을_열면_그_경매가_지금부터_진행_시간_동안_입찰을_받는다() {
		LiveShow show = liveShow(LiveShowStatus.LIVE);
		auction(1L, HOST_ID);
		auction(2L, HOST_ID);
		List<LiveShowLot> lots = lots(1L, 2L);
		LocalDateTime before = LocalDateTime.now();

		service.openNextLot(SHOW_ID, HOST_ID);

		Auction opened = auctions.get(1L);
		assertThat(opened.getStatus()).isEqualTo(AuctionStatus.ONGOING);
		assertThat(opened.getAuctionEndAt()).isAfterOrEqualTo(before.plusMinutes(5));
		assertThat(auctions.get(2L).getStatus()).isEqualTo(AuctionStatus.PREVIEW);
		assertThat(lots.get(0).getStatus()).isEqualTo(LotStatus.OPEN);
		assertThat(show.getCurrentLotId()).isEqualTo(lots.get(0).getId());
		verify(eventPublisher).publishEvent(any(AuctionLiveChangedEvent.class));
	}

	@Test
	void 현재_작품이_마감되기_전에는_다음_작품을_열_수_없다() {
		liveShow(LiveShowStatus.LIVE);
		auction(1L, HOST_ID);
		auction(2L, HOST_ID);
		lots(1L, 2L);
		service.openNextLot(SHOW_ID, HOST_ID);

		assertThatThrownBy(() -> service.openNextLot(SHOW_ID, HOST_ID)).isInstanceOf(LiveShowConflictException.class);
		assertThat(auctions.get(2L).getStatus()).isEqualTo(AuctionStatus.PREVIEW);
	}

	@Test
	void 현재_작품이_마감되면_다음_작품으로_넘어간다() {
		LiveShow show = liveShow(LiveShowStatus.LIVE);
		auction(1L, HOST_ID);
		auction(2L, HOST_ID);
		List<LiveShowLot> lots = lots(1L, 2L);
		service.openNextLot(SHOW_ID, HOST_ID);
		auctions.get(1L).overrideStatus(AuctionStatus.CLOSED);

		service.openNextLot(SHOW_ID, HOST_ID);

		assertThat(lots.get(0).getStatus()).isEqualTo(LotStatus.DONE);
		assertThat(lots.get(1).getStatus()).isEqualTo(LotStatus.OPEN);
		assertThat(auctions.get(2L).getStatus()).isEqualTo(AuctionStatus.ONGOING);
		assertThat(show.getCurrentLotId()).isEqualTo(lots.get(1).getId());
	}

	@Test
	void 남은_작품이_없거나_방송_중이_아니면_열_수_없다() {
		liveShow(LiveShowStatus.LIVE);
		auction(1L, HOST_ID);
		lots(1L);
		service.openNextLot(SHOW_ID, HOST_ID);
		auctions.get(1L).overrideStatus(AuctionStatus.CLOSED);
		assertThatThrownBy(() -> service.openNextLot(SHOW_ID, HOST_ID)).isInstanceOf(LiveShowConflictException.class);

		liveShow(LiveShowStatus.SCHEDULED);
		assertThatThrownBy(() -> service.openNextLot(SHOW_ID, HOST_ID)).isInstanceOf(LiveShowConflictException.class);
	}

	@Test
	void 진행자가_다시_연결하면_같은_라이브를_유지하고_재연결_안내를_해제한다() {
		LiveShow show = liveShow(LiveShowStatus.LIVE);
		lots();

		service.recordPublisherPresence(SHOW_ID, false, FIRST_CHECK, RECONNECT_GRACE, MAX_OBSERVATION_GAP);
		assertThat(service.getState(SHOW_ID).hostReconnecting()).isTrue();
		assertThat(service.getDetail(SHOW_ID).hostReconnecting()).isTrue();

		service.recordPublisherPresence(SHOW_ID, true, FIRST_CHECK.plusSeconds(90), RECONNECT_GRACE, MAX_OBSERVATION_GAP);
		// 먼저 보냈으나 늦게 돌아온 IVS 조회가 재연결을 취소하면 안 된다.
		service.recordPublisherPresence(SHOW_ID, false, FIRST_CHECK.plusSeconds(60), RECONNECT_GRACE, MAX_OBSERVATION_GAP);

		assertThat(show.isLive()).isTrue();
		assertThat(show.isHostReconnecting()).isFalse();
		verify(eventPublisher).publishEvent(new LiveShowStateChangedEvent(
				new ShowStateResponse(SHOW_ID, LiveShowStatus.LIVE, true, null, null, false)));
		verify(eventPublisher).publishEvent(new LiveShowStateChangedEvent(
				new ShowStateResponse(SHOW_ID, LiveShowStatus.LIVE, false, null, null, false)));
		verifyNoInteractions(ivsStageClient);
	}

	@Test
	void 유예_경과_후에도_연결되지_않으면_방송만_종료하고_진행_중_입찰은_유지한다() {
		LiveShow show = liveShow(LiveShowStatus.LIVE);
		Auction current = auction(1L, HOST_ID);
		auction(2L, HOST_ID);
		List<LiveShowLot> lots = lots(1L, 2L);
		service.openNextLot(SHOW_ID, HOST_ID);
		LocalDateTime bidDeadline = current.getAuctionEndAt();
		clearInvocations(eventPublisher, transactionManager);

		service.recordPublisherPresence(SHOW_ID, false, FIRST_CHECK, RECONNECT_GRACE, MAX_OBSERVATION_GAP);
		service.recordPublisherPresence(SHOW_ID, false, FIRST_CHECK.plusSeconds(45), RECONNECT_GRACE, MAX_OBSERVATION_GAP);
		service.recordPublisherPresence(SHOW_ID, false, FIRST_CHECK.plusSeconds(90), RECONNECT_GRACE, MAX_OBSERVATION_GAP);
		service.recordPublisherPresence(SHOW_ID, false, FIRST_CHECK.plusSeconds(119), RECONNECT_GRACE, MAX_OBSERVATION_GAP);
		assertThat(show.isLive()).isTrue();
		service.recordPublisherPresence(SHOW_ID, false, FIRST_CHECK.plus(RECONNECT_GRACE), RECONNECT_GRACE, MAX_OBSERVATION_GAP);

		assertThat(show.getStatus()).isEqualTo(LiveShowStatus.ENDED);
		assertThat(show.isHostReconnecting()).isFalse();
		assertThat(current.getStatus()).isEqualTo(AuctionStatus.ONGOING);
		assertThat(current.getAuctionEndAt()).isEqualTo(bidDeadline);
		verify(lotRepository).deleteAll(List.of(lots.get(1)));
		verify(eventPublisher).publishEvent(argThat((Object event) ->
				event instanceof LiveShowStateChangedEvent changed && changed.state().status() == LiveShowStatus.ENDED));
		InOrder order = inOrder(transactionManager, ivsStageClient);
		order.verify(transactionManager, times(5)).commit(any());
		order.verify(ivsStageClient).deleteStageIfExists("arn:stage");
	}

	@Test
	void IVS_조회_실패는_진행자_이탈이나_시간_초과로_처리하지_않는다() {
		LiveShow show = liveShow(LiveShowStatus.LIVE);
		when(showRepository.findByStatusOrderByIdDesc(LiveShowStatus.LIVE)).thenReturn(List.of(show));
		when(ivsStageClient.hasConnectedShowPublisher("arn:stage", HOST_ID))
				.thenThrow(new RuntimeException("IVS temporarily unavailable"));

		service.checkPublisherPresence(RECONNECT_GRACE, MAX_OBSERVATION_GAP);

		assertThat(show.isLive()).isTrue();
		assertThat(show.isHostReconnecting()).isFalse();
		verifyNoInteractions(eventPublisher, transactionManager);
	}

	@Test
	void 긴_IVS_조회_공백_뒤에도_진행자가_없으면_유예를_새로_시작한다() {
		LiveShow show = liveShow(LiveShowStatus.LIVE);
		lots();
		Instant firstMissing = Instant.now().minus(RECONNECT_GRACE).minusSeconds(10);
		service.recordPublisherPresence(SHOW_ID, false, firstMissing, RECONNECT_GRACE, MAX_OBSERVATION_GAP);
		when(showRepository.findByStatusOrderByIdDesc(LiveShowStatus.LIVE)).thenReturn(List.of(show));
		when(ivsStageClient.hasConnectedShowPublisher("arn:stage", HOST_ID))
				.thenThrow(new IllegalStateException("IVS unavailable"), new IllegalStateException("IVS unavailable"))
				.thenReturn(false);

		service.checkPublisherPresence(RECONNECT_GRACE, MAX_OBSERVATION_GAP);
		service.checkPublisherPresence(RECONNECT_GRACE, MAX_OBSERVATION_GAP);
		assertThat(show.getPublisherMissingSince()).isEqualTo(firstMissing);

		service.checkPublisherPresence(RECONNECT_GRACE, MAX_OBSERVATION_GAP);

		assertThat(show.getStatus()).isEqualTo(LiveShowStatus.LIVE);
		assertThat(show.isHostReconnecting()).isTrue();
		Instant missingAfterRecovery = show.getPublisherMissingSince();
		assertThat(missingAfterRecovery).isAfter(firstMissing.plus(RECONNECT_GRACE));
		verify(ivsStageClient, never()).deleteStageIfExists(any());
		verify(eventPublisher, times(1)).publishEvent(any(LiveShowStateChangedEvent.class));

		service.recordPublisherPresence(SHOW_ID, false, missingAfterRecovery.plusSeconds(45),
				RECONNECT_GRACE, MAX_OBSERVATION_GAP);
		service.recordPublisherPresence(SHOW_ID, false, missingAfterRecovery.plusSeconds(90),
				RECONNECT_GRACE, MAX_OBSERVATION_GAP);
		service.recordPublisherPresence(SHOW_ID, false, missingAfterRecovery.plus(RECONNECT_GRACE).minusSeconds(1),
				RECONNECT_GRACE, MAX_OBSERVATION_GAP);
		assertThat(show.isLive()).isTrue();

		service.recordPublisherPresence(SHOW_ID, false, missingAfterRecovery.plus(RECONNECT_GRACE),
				RECONNECT_GRACE, MAX_OBSERVATION_GAP);
		assertThat(show.getStatus()).isEqualTo(LiveShowStatus.ENDED);
		verify(ivsStageClient).deleteStageIfExists("arn:stage");
	}

	@Test
	void 종료하면_스테이지를_지우고_열지_않은_작품은_편성에서_뺀다() {
		LiveShow show = liveShow(LiveShowStatus.LIVE);
		auction(1L, HOST_ID);
		auction(2L, HOST_ID);
		List<LiveShowLot> lots = lots(1L, 2L);
		service.openNextLot(SHOW_ID, HOST_ID);

		DetailResponse response = service.end(SHOW_ID, HOST_ID);

		assertThat(show.getStatus()).isEqualTo(LiveShowStatus.ENDED);
		verify(ivsStageClient).deleteStageIfExists("arn:stage");
		verify(lotRepository).deleteAll(List.of(lots.get(1)));
		assertThat(response.lots()).extracting(lot -> lot.auctionId()).containsExactly(1L);
		// 입찰 중이던 작품은 원래 마감 시각까지 계속 받는다.
		assertThat(auctions.get(1L).getStatus()).isEqualTo(AuctionStatus.ONGOING);
		assertThat(auctions.get(2L).getStatus()).isEqualTo(AuctionStatus.PREVIEW);
	}

	@Test
	void 끝난_라이브는_다시_시작할_수_없다() {
		LiveShow show = liveShow(LiveShowStatus.LIVE);
		lots();
		service.end(SHOW_ID, HOST_ID);

		assertThatThrownBy(() -> service.start(SHOW_ID, HOST_ID)).isInstanceOf(LiveShowConflictException.class);
		assertThat(show.getStatus()).isEqualTo(LiveShowStatus.ENDED);
	}

	// ---- 시작 전 취소 (#193) ----

	@Test
	void 진행자가_시작_전_라이브를_취소하면_편성을_모두_빼고_스테이지와_경매는_건드리지_않는다() {
		LiveShow show = liveShow(LiveShowStatus.SCHEDULED);
		auction(1L, HOST_ID);
		auction(2L, HOST_ID);
		List<LiveShowLot> lots = lots(1L, 2L);

		DetailResponse response = service.cancel(SHOW_ID, HOST_ID);

		assertThat(show.getStatus()).isEqualTo(LiveShowStatus.ENDED);
		assertThat(show.isCanceled()).isTrue();
		assertThat(response.status()).isEqualTo(LiveShowStatus.ENDED);
		assertThat(response.canceledAt()).isNotNull();
		assertThat(response.startedAt()).isNull();
		assertThat(response.lots()).isEmpty();
		verify(lotRepository).deleteAll(lots);
		verifyNoInteractions(ivsStageClient);
		assertThat(auctions.get(1L).getStatus()).isEqualTo(AuctionStatus.PREVIEW);
		assertThat(auctions.get(2L).getStatus()).isEqualTo(AuctionStatus.PREVIEW);
		verify(eventPublisher).publishEvent(new LiveShowStateChangedEvent(
				new ShowStateResponse(SHOW_ID, LiveShowStatus.ENDED, false, null, null, true)));
	}

	@Test
	void 진행자가_아니면_취소할_수_없다() {
		LiveShow show = liveShow(LiveShowStatus.SCHEDULED);
		lots(1L);

		assertThatThrownBy(() -> service.cancel(SHOW_ID, OTHER_ID)).isInstanceOf(LiveShowAccessDeniedException.class);
		assertThat(show.getStatus()).isEqualTo(LiveShowStatus.SCHEDULED);
		verify(lotRepository, never()).deleteAll(anyList());
	}

	@Test
	void 방송_중인_라이브는_취소하지_않고_종료를_안내한다() {
		LiveShow show = liveShow(LiveShowStatus.LIVE);
		lots(1L);

		assertThatThrownBy(() -> service.cancel(SHOW_ID, HOST_ID))
				.isInstanceOf(LiveShowConflictException.class)
				.hasMessageContaining("방송 종료");
		assertThat(show.getStatus()).isEqualTo(LiveShowStatus.LIVE);
		verify(lotRepository, never()).deleteAll(anyList());
	}

	@Test
	void 방송을_마친_라이브는_취소할_수_없다() {
		LiveShow show = liveShow(LiveShowStatus.LIVE);
		lots();
		service.end(SHOW_ID, HOST_ID);
		clearInvocations(lotRepository);

		assertThatThrownBy(() -> service.cancel(SHOW_ID, HOST_ID)).isInstanceOf(LiveShowConflictException.class);
		assertThat(show.isCanceled()).isFalse();
		verify(lotRepository, never()).deleteAll(anyList());
	}

	@Test
	void 취소를_다시_보내면_상태를_바꾸지_않고_같은_결과를_돌려준다() {
		LiveShow show = liveShow(LiveShowStatus.SCHEDULED);
		lots(1L);
		DetailResponse first = service.cancel(SHOW_ID, HOST_ID);
		clearInvocations(lotRepository, eventPublisher);

		DetailResponse second = service.cancel(SHOW_ID, HOST_ID);

		assertThat(second.status()).isEqualTo(LiveShowStatus.ENDED);
		assertThat(second.canceledAt()).isEqualTo(first.canceledAt());
		assertThat(show.getCanceledAt()).isEqualTo(first.canceledAt());
		verify(lotRepository, never()).deleteAll(anyList());
		verifyNoInteractions(eventPublisher);
	}

	@Test
	void 취소한_라이브는_시작할_수_없다() {
		liveShow(LiveShowStatus.SCHEDULED);
		lots();
		service.cancel(SHOW_ID, HOST_ID);

		assertThatThrownBy(() -> service.start(SHOW_ID, HOST_ID)).isInstanceOf(LiveShowConflictException.class);
		verifyNoInteractions(ivsStageClient);
	}

	@Test
	void 스테이지를_만드는_사이_취소되면_시작을_거절하고_만든_스테이지를_지운다() {
		LiveShow show = liveShow(LiveShowStatus.SCHEDULED);
		lots();
		when(ivsStageClient.createShowStage(SHOW_ID)).thenAnswer(invocation -> {
			show.cancel(LocalDateTime.now());
			return "arn:stage";
		});

		assertThatThrownBy(() -> service.start(SHOW_ID, HOST_ID)).isInstanceOf(LiveShowConflictException.class);

		assertThat(show.getStatus()).isEqualTo(LiveShowStatus.ENDED);
		assertThat(show.isCanceled()).isTrue();
		assertThat(show.getStageArn()).isNull();
		verify(ivsStageClient).deleteStageIfExists("arn:stage");
	}

	@Test
	void 목록은_취소한_라이브를_빼고_조회한다() {
		when(showRepository.findByStatusAndCanceledAtIsNullOrderByIdDesc(LiveShowStatus.ENDED)).thenReturn(List.of());

		assertThat(service.list(LiveShowStatus.ENDED)).isEmpty();
		verify(showRepository).findByStatusAndCanceledAtIsNullOrderByIdDesc(LiveShowStatus.ENDED);
		verify(showRepository, never()).findByStatusOrderByIdDesc(any());
	}

	// ---- IVS 호출과 트랜잭션 ----

	@Test
	void 시작은_스테이지를_트랜잭션_밖에서_만든_뒤_짧은_트랜잭션으로_반영한다() {
		liveShow(LiveShowStatus.SCHEDULED);
		lots();
		when(ivsStageClient.createShowStage(SHOW_ID)).thenReturn("arn:stage");

		service.start(SHOW_ID, HOST_ID);

		InOrder order = inOrder(ivsStageClient, transactionManager, showRepository);
		order.verify(ivsStageClient).createShowStage(SHOW_ID);
		order.verify(transactionManager).getTransaction(any());
		order.verify(showRepository).findByIdForUpdate(SHOW_ID);
		order.verify(transactionManager).commit(any());
		verify(ivsStageClient, never()).deleteStageIfExists(any());
	}

	@Test
	void 스테이지를_만드는_사이_다른_요청이_먼저_시작하면_만든_스테이지를_지운다() {
		LiveShow show = liveShow(LiveShowStatus.SCHEDULED);
		lots();
		when(ivsStageClient.createShowStage(SHOW_ID)).thenAnswer(invocation -> {
			show.start("arn:other", LocalDateTime.now());
			return "arn:mine";
		});

		assertThatThrownBy(() -> service.start(SHOW_ID, HOST_ID)).isInstanceOf(LiveShowConflictException.class);

		verify(ivsStageClient).deleteStageIfExists("arn:mine");
		verify(ivsStageClient, never()).deleteStageIfExists("arn:other");
		verify(transactionManager).rollback(any());
	}

	@Test
	void 시작_커밋이_실패하면_만든_스테이지를_지운다() {
		liveShow(LiveShowStatus.SCHEDULED);
		lots();
		when(ivsStageClient.createShowStage(SHOW_ID)).thenReturn("arn:stage");
		doThrow(new TransactionSystemException("commit failed")).when(transactionManager).commit(any());

		assertThatThrownBy(() -> service.start(SHOW_ID, HOST_ID)).isInstanceOf(TransactionSystemException.class);

		verify(ivsStageClient).deleteStageIfExists("arn:stage");
	}

	@Test
	void 시작_전이_아니면_스테이지를_만들지_않는다() {
		liveShow(LiveShowStatus.LIVE);

		assertThatThrownBy(() -> service.start(SHOW_ID, HOST_ID)).isInstanceOf(LiveShowConflictException.class);

		verifyNoInteractions(ivsStageClient, transactionManager);
	}

	@Test
	void 종료는_커밋한_뒤에_스테이지를_지운다() {
		liveShow(LiveShowStatus.LIVE);
		lots();

		service.end(SHOW_ID, HOST_ID);

		InOrder order = inOrder(transactionManager, ivsStageClient);
		order.verify(transactionManager).commit(any());
		order.verify(ivsStageClient).deleteStageIfExists("arn:stage");
	}

	@Test
	void 종료_커밋이_실패하면_스테이지를_지우지_않는다() {
		liveShow(LiveShowStatus.LIVE);
		lots();
		doThrow(new TransactionSystemException("commit failed")).when(transactionManager).commit(any());

		assertThatThrownBy(() -> service.end(SHOW_ID, HOST_ID)).isInstanceOf(TransactionSystemException.class);

		verifyNoInteractions(ivsStageClient);
	}

	@Test
	void 스테이지_삭제가_실패해도_종료_결과를_돌려준다() {
		LiveShow show = liveShow(LiveShowStatus.LIVE);
		lots();
		doThrow(new RuntimeException("aws down")).when(ivsStageClient).deleteStageIfExists("arn:stage");

		DetailResponse response = service.end(SHOW_ID, HOST_ID);

		assertThat(response.status()).isEqualTo(LiveShowStatus.ENDED);
		assertThat(show.getStatus()).isEqualTo(LiveShowStatus.ENDED);
		// 삭제에 실패했으니 stageArn을 남겨 정리 스케줄러가 다시 시도하게 한다.
		verify(showRepository, never()).clearStageArn(any(), any());
	}

	// ---- 남은 스테이지 정리 ----

	@Test
	void 종료하며_스테이지를_지우면_stageArn을_비운다() {
		liveShow(LiveShowStatus.LIVE);
		lots();

		service.end(SHOW_ID, HOST_ID);

		verify(showRepository).clearStageArn(SHOW_ID, "arn:stage");
	}

	@Test
	void 종료_때_못_지운_스테이지는_다음_정리_주기에_지운다() {
		LiveShow show = liveShow(LiveShowStatus.LIVE);
		lots();
		doThrow(new RuntimeException("aws down")).doNothing().when(ivsStageClient).deleteStageIfExists("arn:stage");
		service.end(SHOW_ID, HOST_ID);
		when(showRepository.findTop50ByStatusAndStageArnIsNotNullOrderByIdAsc(LiveShowStatus.ENDED))
				.thenReturn(List.of(show));

		int cleaned = service.cleanUpEndedStages();

		assertThat(cleaned).isEqualTo(1);
		verify(ivsStageClient, times(2)).deleteStageIfExists("arn:stage");
		verify(showRepository).clearStageArn(SHOW_ID, "arn:stage");
	}

	@Test
	void 정리_중_삭제가_또_실패하면_stageArn을_남기고_다음_라이브를_계속_정리한다() {
		LiveShow failing = LiveShow.create(HOST_ID, "A", null, null, LocalDateTime.now());
		ReflectionTestUtils.setField(failing, "id", 7L);
		ReflectionTestUtils.setField(failing, "stageArn", "arn:a");
		LiveShow ok = LiveShow.create(HOST_ID, "B", null, null, LocalDateTime.now());
		ReflectionTestUtils.setField(ok, "id", 8L);
		ReflectionTestUtils.setField(ok, "stageArn", "arn:b");
		when(showRepository.findTop50ByStatusAndStageArnIsNotNullOrderByIdAsc(LiveShowStatus.ENDED))
				.thenReturn(List.of(failing, ok));
		doThrow(new RuntimeException("aws down")).when(ivsStageClient).deleteStageIfExists("arn:a");

		assertThat(service.cleanUpEndedStages()).isEqualTo(1);

		verify(showRepository, never()).clearStageArn(7L, "arn:a");
		verify(showRepository).clearStageArn(8L, "arn:b");
	}

	// ---- show-state 이벤트 ----

	@Test
	void 시작_다음_작품_종료마다_라이브_상태_이벤트를_발행한다() {
		LiveShow show = liveShow(LiveShowStatus.SCHEDULED);
		auction(1L, HOST_ID);
		List<LiveShowLot> lots = lots(1L);
		when(ivsStageClient.createShowStage(SHOW_ID)).thenReturn("arn:stage");

		service.start(SHOW_ID, HOST_ID);
		service.openNextLot(SHOW_ID, HOST_ID);
		service.end(SHOW_ID, HOST_ID);

		org.mockito.ArgumentCaptor<Object> captor = org.mockito.ArgumentCaptor.forClass(Object.class);
		verify(eventPublisher, atLeastOnce()).publishEvent(captor.capture());
		List<ShowStateResponse> states = captor.getAllValues().stream()
				.filter(LiveShowStateChangedEvent.class::isInstance)
				.map(event -> ((LiveShowStateChangedEvent) event).state())
				.toList();
		assertThat(states).hasSize(3);

		assertThat(states).extracting(ShowStateResponse::status)
				.containsExactly(LiveShowStatus.LIVE, LiveShowStatus.LIVE, LiveShowStatus.ENDED);
		assertThat(states.get(0).currentLot()).isNull();
		assertThat(states.get(1).currentLotId()).isEqualTo(lots.get(0).getId());
		assertThat(states.get(1).currentLot().auctionId()).isEqualTo(1L);
		assertThat(states.get(1).currentLot().status()).isEqualTo(LotStatus.OPEN);
		assertThat(states.get(2).showId()).isEqualTo(show.getId());
	}

	@Test
	void 현재_상태를_조회한다() {
		LiveShow show = liveShow(LiveShowStatus.LIVE);
		auction(1L, HOST_ID);
		lots(1L);
		service.openNextLot(SHOW_ID, HOST_ID);

		ShowStateResponse state = service.getState(SHOW_ID);

		assertThat(state.status()).isEqualTo(LiveShowStatus.LIVE);
		assertThat(state.currentLotId()).isEqualTo(show.getCurrentLotId());
		assertThat(state.currentLot().artworkTitle()).isEqualTo("작품1");
	}

	// ---- 작품 정보 ----

	@Test
	void 작품마다_작가명과_제작연도를_한_번에_모아_돌려준다() {
		liveShow(LiveShowStatus.SCHEDULED);
		auction(1L, HOST_ID);
		auction(2L, HOST_ID);
		lots(1L, 2L);

		DetailResponse response = service.getDetail(SHOW_ID);

		assertThat(response.lots()).extracting(LotResponse::artistName).containsOnly("김작가");
		assertThat(response.lots()).extracting(LotResponse::productionYear).containsOnly(2024);
		verify(artistRepository, times(1)).findAllById(anyCollection());
		verify(artworkRepository, never()).findById(any());
	}

	@Test
	void 작가가_없으면_작가명은_null이다() {
		liveShow(LiveShowStatus.SCHEDULED);
		auction(1L, HOST_ID);
		lots(1L);
		when(artistRepository.findAllById(anyCollection())).thenReturn(List.of());

		DetailResponse response = service.getDetail(SHOW_ID);

		assertThat(response.lots().get(0).artistName()).isNull();
		assertThat(response.lots().get(0).productionYear()).isEqualTo(2024);
	}
}
