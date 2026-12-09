package com.petmall.controller;

import com.petmall.common.PageResult;
import com.petmall.common.Result;
import com.petmall.dto.ProductQuery;
import com.petmall.entity.Product;
import com.petmall.service.ProductService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import javax.servlet.http.HttpServletRequest;
import java.math.BigDecimal;
import java.util.List;

@RestController
@RequestMapping("/product")
public class ProductController {
    @Autowired
    private ProductService productService;

    @GetMapping("/public/list")
    public Result<PageResult<Product>> getProductList(@RequestParam(required = false) String name,
                                                      @RequestParam(required = false) Long categoryId,
                                                      @RequestParam(required = false) Integer status,
                                                      @RequestParam(defaultValue = "1") Integer page,
                                                      @RequestParam(defaultValue = "12") Integer size,
                                                      @RequestParam(required = false) String sort,
                                                      @RequestParam(required = false) BigDecimal minPrice,
                                                      @RequestParam(required = false) BigDecimal maxPrice) {
        ProductQuery query = new ProductQuery();
        query.setName(name);
        query.setCategoryId(categoryId);
        query.setStatus(status);
        query.setSort(sort);
        query.setMinPrice(minPrice);
        query.setMaxPrice(maxPrice);
        applyPage(query, page, size);
        return Result.success(productService.getCachedPublicPage(query, "list"));
    }

    @GetMapping("/public/search")
    public Result<PageResult<Product>> searchProducts(@RequestParam String keyword,
                                                      @RequestParam(defaultValue = "1") Integer page,
                                                      @RequestParam(defaultValue = "12") Integer size,
                                                      @RequestParam(required = false) String sort,
                                                      @RequestParam(required = false) BigDecimal minPrice,
                                                      @RequestParam(required = false) BigDecimal maxPrice) {
        ProductQuery query = new ProductQuery();
        query.setKeyword(keyword);
        query.setSort(sort);
        query.setMinPrice(minPrice);
        query.setMaxPrice(maxPrice);
        applyPage(query, page, size);
        return Result.success(productService.getCachedPublicPage(query, "search"));
    }

    /** 页码与页大小收敛：size 上限 60，避免一次性把整库拉出来。 */
    private void applyPage(ProductQuery query, Integer page, Integer size) {
        int p = (page == null || page < 1) ? 1 : page;
        int s = (size == null || size < 1) ? 12 : Math.min(size, 60);
        query.setSize(s);
        query.setOffset((p - 1) * s);
    }

    @GetMapping("/public/{id}")
    public Result<Product> getProductById(@PathVariable Long id) {
        Product product = productService.getProductById(id);
        return Result.success(product);
    }

    // 商家接口
    @GetMapping("/merchant/list")
    public Result<PageResult<Product>> getMerchantProducts(@RequestParam(required = false) String name,
                                                           @RequestParam(required = false) Long categoryId,
                                                           @RequestParam(required = false) Integer status,
                                                           @RequestParam(defaultValue = "1") Integer page,
                                                           @RequestParam(defaultValue = "10") Integer size,
                                                           HttpServletRequest request) {
        Integer role = (Integer) request.getAttribute("role");
        if (role != 1) {
            return Result.error(403, "无权限访问");
        }
        Long merchantId = (Long) request.getAttribute("userId");
        ProductQuery query = new ProductQuery();
        query.setName(name); query.setCategoryId(categoryId);
        query.setStatus(status); query.setMerchantId(merchantId);
        applyPage(query, page, size);
        return Result.success(productService.getCachedPage(query));
    }

    @PostMapping("/merchant/add")
    public Result<String> addProduct(@RequestBody Product product, HttpServletRequest request) {
        Integer role = (Integer) request.getAttribute("role");
        if (role != 1) {
            return Result.error(403, "无权限访问");
        }
        Long merchantId = (Long) request.getAttribute("userId");
        product.setMerchantId(merchantId);
        if (productService.addProduct(product)) {
            return Result.success("商品添加成功");
        }
        return Result.error("商品添加失败");
    }

    @PutMapping("/merchant/update")
    public Result<String> updateProduct(@RequestBody Product product, HttpServletRequest request) {
        Integer role = (Integer) request.getAttribute("role");
        if (role != 1) {
            return Result.error(403, "无权限访问");
        }
        Long merchantId = (Long) request.getAttribute("userId");
        Product existProduct = productService.getProductById(product.getId());
        if (existProduct == null || !existProduct.getMerchantId().equals(merchantId)) {
            return Result.error("商品不存在或无权限");
        }
        product.setMerchantId(merchantId);
        if (productService.updateProduct(product)) {
            return Result.success("商品更新成功");
        }
        return Result.error("商品更新失败");
    }

    @PutMapping("/merchant/status")
    public Result<String> updateProductStatus(@RequestBody Product product, HttpServletRequest request) {
        Integer role = (Integer) request.getAttribute("role");
        if (role != 1) {
            return Result.error(403, "无权限访问");
        }
        Long merchantId = (Long) request.getAttribute("userId");
        Product existProduct = productService.getProductById(product.getId());
        if (existProduct == null || !existProduct.getMerchantId().equals(merchantId)) {
            return Result.error("商品不存在或无权限");
        }
        if (productService.updateProductStatus(product.getId(), product.getStatus())) {
            return Result.success("状态更新成功");
        }
        return Result.error("状态更新失败");
    }

    // 管理员接口
    @GetMapping("/admin/list")
    public Result<PageResult<Product>> getAllProducts(@RequestParam(required = false) String name,
                                                      @RequestParam(required = false) Long categoryId,
                                                      @RequestParam(required = false) Integer status,
                                                      @RequestParam(defaultValue = "1") Integer page,
                                                      @RequestParam(defaultValue = "10") Integer size,
                                                      HttpServletRequest request) {
        Integer role = (Integer) request.getAttribute("role");
        if (role != 2) {
            return Result.error(403, "无权限访问");
        }
        ProductQuery query = new ProductQuery();
        query.setName(name); query.setCategoryId(categoryId); query.setStatus(status);
        applyPage(query, page, size);
        return Result.success(productService.getCachedPage(query));
    }

    @PutMapping("/admin/status")
    public Result<String> adminUpdateProductStatus(@RequestBody Product product, HttpServletRequest request) {
        Integer role = (Integer) request.getAttribute("role");
        if (role != 2) {
            return Result.error(403, "无权限访问");
        }
        if (productService.updateProductStatus(product.getId(), product.getStatus())) {
            return Result.success("状态更新成功");
        }
        return Result.error("状态更新失败");
    }

    @DeleteMapping("/admin/{id}")
    public Result<String> deleteProduct(@PathVariable Long id, HttpServletRequest request) {
        Integer role = (Integer) request.getAttribute("role");
        if (role != 2) {
            return Result.error(403, "无权限访问");
        }
        if (productService.deleteProduct(id)) {
            return Result.success("商品删除成功");
        }
        return Result.error("商品删除失败");
    }
}



