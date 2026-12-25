package com.hazelngrazel.app.entity;

import java.math.BigDecimal;


public class ProductVariantEntity {

    private Long variantId;

    private Long productId;
    
    private String type; // CAVITY, PIECES, STANDARD

    private String value; // 2,4,6 or 12,24 etc

    private BigDecimal price;

	public Long getVariantId() {
		return variantId;
	}

	public void setVariantId(Long variantId) {
		this.variantId = variantId;
	}

	public Long getProductId() {
		return productId;
	}

	public void setProductId(Long productId) {
		this.productId = productId;
	}

	public String getType() {
		return type;
	}

	public void setType(String type) {
		this.type = type;
	}

	public String getValue() {
		return value;
	}

	public void setValue(String value) {
		this.value = value;
	}

	public BigDecimal getPrice() {
		return price;
	}

	public void setPrice(BigDecimal price) {
		this.price = price;
	}
}