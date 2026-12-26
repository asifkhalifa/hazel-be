package com.hazelngrazel.app.serviceImpl;

import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import com.hazelngrazel.app.dto.GalleryDataRequest;
import com.hazelngrazel.app.dto.GalleryDataResponse;
import com.hazelngrazel.app.dto.PageResponse;
import com.hazelngrazel.app.entity.GalleryEntity;
import com.hazelngrazel.app.helper.FileUploadHelper;
import com.hazelngrazel.app.cache.AppCaches;
import com.hazelngrazel.app.cache.ReadThroughCache;
import com.hazelngrazel.app.cache.Snapshot;
import com.hazelngrazel.app.repository.GalleryRepository;
import com.hazelngrazel.app.serviceI.GalleryServiceI;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

@Service
public class GalleryServiceImpl implements GalleryServiceI {
	
	@Autowired
	GalleryRepository galleryRepository;
	
	@Autowired
	FileUploadHelper fileUploadHelper;

	@Autowired
	ReadThroughCache cache;

	private static final Sort NEWEST_FIRST = Sort.by(Sort.Direction.DESC, "createdTm");

	@AppCaches.EvictGallery
	@Override
	public void uploadData(GalleryDataRequest request) {
		Map data = fileUploadHelper.uploadFile(request.getFile());
		String secureUrl = (String) data.get("secure_url");
		GalleryEntity entity = new GalleryEntity();
		entity.setIsDisabled(request.getIsDisabled());
		entity.setImageUrl(secureUrl);
		galleryRepository.save(entity);
	}
	
	/** Answered from memory; D1 is queried per request only if there are too many images for a snapshot. */
	@Override
	public PageResponse<GalleryDataResponse> getAllImages(Boolean isDisabled, Integer page, Integer size) {

	    Pageable pageable = PageRequest.of(page, size, NEWEST_FIRST);

	    Page<GalleryEntity> galleryPage;

	    Snapshot<GalleryEntity> all = cache.get(AppCaches.GALLERY, Snapshot.KEY, this::loadSnapshot);
	    if (all.complete()) {
	        galleryPage = all.page(image -> isDisabled == null || isDisabled.equals(image.getIsDisabled()), pageable);
	    } else {
	        galleryPage = cache.get(AppCaches.GALLERY, isDisabled + ":" + page + ":" + size,
	                () -> isDisabled == null
	                        ? galleryRepository.findAll(pageable)
	                        : galleryRepository.findAllByIsDisabled(isDisabled, pageable));
	    }

	    List<GalleryDataResponse> data = galleryPage.getContent()
	            .stream()
	            .map(entity -> {

	                GalleryDataResponse galleryResponse =
	                        new GalleryDataResponse();

	                galleryResponse.setId(entity.getId());
	                galleryResponse.setImageUrl(entity.getImageUrl());
	                galleryResponse.setIsDisabled(entity.getIsDisabled());
	                galleryResponse.setCreatedTm(entity.getCreatedTm());
	                galleryResponse.setUpdatedTm(entity.getUpdatedTm());

	                return galleryResponse;
	            })
	            .toList();

	    PageResponse<GalleryDataResponse> pageResponse =
	            new PageResponse<>();

	    pageResponse.setContent(data);
	    pageResponse.setPage(galleryPage.getNumber());
	    pageResponse.setSize(galleryPage.getSize());
	    pageResponse.setTotalElements(galleryPage.getTotalElements());
	    pageResponse.setTotalPages(galleryPage.getTotalPages());
	    pageResponse.setLast(galleryPage.isLast());

	    return pageResponse;
	}

	@Override
	public void refreshCache() {
	    cache.refresh(AppCaches.GALLERY, Snapshot.KEY, this::loadSnapshot);
	}

	/** All images, newest first, in one D1 request. */
	private Snapshot<GalleryEntity> loadSnapshot() {
	    return Snapshot.of(galleryRepository.findAll(PageRequest.of(0, Snapshot.MAX_ROWS, NEWEST_FIRST)));
	}

	@AppCaches.EvictGallery
	@Override
	public void updateStatus(Long id, Boolean isDisabled) {
		// One D1 request
		if (!galleryRepository.updateStatus(id, isDisabled)) {
			throw new RuntimeException("Image not found");
		}
	}
}