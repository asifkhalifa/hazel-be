package com.hazelngrazel.app.entity;

import java.time.LocalDateTime;



public class GalleryEntity {
	
	private Long id;
	
	private String imageUrl;
	
	private LocalDateTime createdTm;
	
	private Boolean isDisabled = false;
	
	private LocalDateTime updatedTm;

	public Long getId() {
		return id;
	}

	public void setId(Long id) {
		this.id = id;
	}

	public String getImageUrl() {
		return imageUrl;
	}

	public void setImageUrl(String imageUrl) {
		this.imageUrl = imageUrl;
	}

	public LocalDateTime getCreatedTm() {
		return createdTm;
	}

	public void setCreatedTm(LocalDateTime createdTm) {
		this.createdTm = createdTm;
	}

	public Boolean getIsDisabled() {
		return isDisabled;
	}

	public void setIsDisabled(Boolean isDisabled) {
		this.isDisabled = isDisabled;
	}

	public LocalDateTime getUpdatedTm() {
		return updatedTm;
	}

	public void setUpdatedTm(LocalDateTime updatedTm) {
		this.updatedTm = updatedTm;
	}

}