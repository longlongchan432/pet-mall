package com.petmall.mapper;

import com.petmall.dto.ProductQuery;
import com.petmall.entity.Product;
import org.apache.ibatis.annotations.Param;
import java.util.List;

public interface ProductMapper {
    Product selectById(Long id);
    /** 列表：offset/size 为空时不限条数（商家端/后台沿用） */
    List<Product> selectList(ProductQuery query);
    long countList(ProductQuery query);
    /** 关键词搜索：同样支持排序、价格区间与分页 */
    List<Product> selectByKeyword(ProductQuery query);
    long countByKeyword(ProductQuery query);
    int insert(Product product);
    int update(Product product);
    /** 增减库存；扣库存（quantity 为负）时返回 0 表示库存不足，调用方据此回滚。 */
    int updateStock(@Param("id") Long id, @Param("quantity") Integer quantity);
    int updateStatus(@Param("id") Long id, @Param("status") Integer status);
    int delete(Long id);
    long countProducts(@Param("merchantId") Long merchantId);
    List<Product> topProducts(@Param("merchantId") Long merchantId, @Param("limit") int limit);
}

