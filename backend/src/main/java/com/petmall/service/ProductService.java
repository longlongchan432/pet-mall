package com.petmall.service;

import com.petmall.common.PageResult;
import com.petmall.dto.ProductQuery;
import com.petmall.entity.Product;
import java.util.List;

public interface ProductService {
    List<Product> getProductList(String name, Long categoryId, Long merchantId, Integer status);
    List<Product> searchProducts(String keyword);
    /** 公开列表：支持分页、排序与价格区间 */
    PageResult<Product> getProductPage(ProductQuery query);

    /** 管理端/商家端分页（带缓存）。merchantId=null 为管理端。 */
    PageResult<Product> getCachedPage(ProductQuery query);

    /** 用户端公开列表/搜索分页（带缓存）。scope 区分 list/search，避免串缓存。 */
    PageResult<Product> getCachedPublicPage(ProductQuery query, String scope);
    /** 公开搜索：支持分页、排序与价格区间 */
    PageResult<Product> searchProductPage(ProductQuery query);
    Product getProductById(Long id);
    boolean addProduct(Product product);
    boolean updateProduct(Product product);
    boolean updateProductStatus(Long id, Integer status);
    boolean deleteProduct(Long id);
}



