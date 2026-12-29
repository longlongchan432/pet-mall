package com.petmall.service.impl;

import com.fasterxml.jackson.core.type.TypeReference;
import com.petmall.common.CacheListHelper;
import com.petmall.common.PageResult;
import com.petmall.dto.ProductQuery;
import com.petmall.entity.Product;
import com.petmall.mapper.ProductMapper;
import com.petmall.mq.RagEventPublisher;
import com.petmall.service.ProductService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class ProductServiceImpl implements ProductService {
    @Autowired private CacheListHelper cacheListHelper;
    @Autowired private RagEventPublisher ragEventPublisher;
    @Autowired
    private ProductMapper productMapper;

    @Override
    public List<Product> getProductList(String name, Long categoryId, Long merchantId, Integer status) {
        ProductQuery query = new ProductQuery();
        query.setName(name);
        query.setCategoryId(categoryId);
        query.setMerchantId(merchantId);
        query.setStatus(status);
        return productMapper.selectList(query);
    }

    @Override
    public List<Product> searchProducts(String keyword) {
        ProductQuery query = new ProductQuery();
        query.setKeyword(keyword);
        return productMapper.selectByKeyword(query);
    }

    @Override
    public PageResult<Product> getProductPage(ProductQuery query) {
        long total = productMapper.countList(query);
        return PageResult.of(total, productMapper.selectList(query));
    }

    @Override
    public PageResult<Product> getCachedPublicPage(ProductQuery query, String scope) {
        Map<String, Object> filters = new HashMap<>();
        filters.put("keyword", query.getKeyword());
        filters.put("name", query.getName());
        filters.put("categoryId", query.getCategoryId());
        filters.put("merchantId", query.getMerchantId());
        filters.put("status", query.getStatus());
        filters.put("sort", query.getSort());
        filters.put("minPrice", query.getMinPrice());
        filters.put("maxPrice", query.getMaxPrice());
        filters.put("offset", query.getOffset());
        filters.put("size", query.getSize());
        boolean search = "search".equals(scope);
        return cacheListHelper.get("product:" + scope, filters,
                new TypeReference<PageResult<Product>>() {},
                () -> search ? searchProductPage(query) : getProductPage(query));
    }

    @Override
    public PageResult<Product> getCachedPage(ProductQuery query) {
        Map<String, Object> filters = new HashMap<>();
        filters.put("name", query.getName());
        filters.put("categoryId", query.getCategoryId());
        filters.put("merchantId", query.getMerchantId());
        filters.put("status", query.getStatus());
        filters.put("offset", query.getOffset());
        filters.put("size", query.getSize());
        return cacheListHelper.get("product", filters,
                new TypeReference<PageResult<Product>>() {},
                () -> getProductPage(query));
    }

    @Override
    public PageResult<Product> searchProductPage(ProductQuery query) {
        long total = productMapper.countByKeyword(query);
        return PageResult.of(total, productMapper.selectByKeyword(query));
    }

    @Override
    public Product getProductById(Long id) {
        return productMapper.selectById(id);
    }

    @Override
    public boolean addProduct(Product product) {
        product.setStatus(1); // 默认上架
        product.setSales(0);
        product.setCreateTime(new Date());
        boolean ok = productMapper.insert(product) > 0;
        if (ok) {
            cacheListHelper.invalidate("product");
            ragEventPublisher.publishProduct(product.getId());   // 新商品进 AI 知识库
        }
        return ok;
    }

    @Override
    public boolean updateProduct(Product product) {
        product.setUpdateTime(new Date());
        boolean ok = productMapper.update(product) > 0;
        if (ok) {
            cacheListHelper.invalidate("product");
            ragEventPublisher.publishProduct(product.getId());   // 描述/价格变了要重建该商品向量
        }
        return ok;
    }

    @Override
    public boolean updateProductStatus(Long id, Integer status) {
        boolean ok = productMapper.updateStatus(id, status) > 0;
        if (ok) {
            cacheListHelper.invalidate("product");
            ragEventPublisher.publishProduct(id);                // 下架 → 索引侧只删不建
        }
        return ok;
    }

    @Override
    public boolean deleteProduct(Long id) {
        boolean ok = productMapper.delete(id) > 0;
        if (ok) {
            cacheListHelper.invalidate("product");
            ragEventPublisher.publishProduct(id);
        }
        return ok;
    }
}



