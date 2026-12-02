package com.artbid.artwork.dto;

public record FavoriteArtworkResponse(
		Long artworkId, String title, String imageUrl, String artistName, Integer productionYear,
		Double widthCm, Double heightCm, Double depthCm, String medium) {
}
