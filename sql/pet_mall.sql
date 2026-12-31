-- MySQL dump 10.13  Distrib 8.0.46, for Win64 (x86_64)
--
-- Host: 127.0.0.1    Database: pet_mall
-- ------------------------------------------------------
-- Server version	8.0.46

/*!40101 SET @OLD_CHARACTER_SET_CLIENT=@@CHARACTER_SET_CLIENT */;
/*!40101 SET @OLD_CHARACTER_SET_RESULTS=@@CHARACTER_SET_RESULTS */;
/*!40101 SET @OLD_COLLATION_CONNECTION=@@COLLATION_CONNECTION */;
/*!50503 SET NAMES utf8mb4 */;
/*!40103 SET @OLD_TIME_ZONE=@@TIME_ZONE */;
/*!40103 SET TIME_ZONE='+00:00' */;
/*!40014 SET @OLD_UNIQUE_CHECKS=@@UNIQUE_CHECKS, UNIQUE_CHECKS=0 */;
/*!40014 SET @OLD_FOREIGN_KEY_CHECKS=@@FOREIGN_KEY_CHECKS, FOREIGN_KEY_CHECKS=0 */;
/*!40101 SET @OLD_SQL_MODE=@@SQL_MODE, SQL_MODE='NO_AUTO_VALUE_ON_ZERO' */;
/*!40111 SET @OLD_SQL_NOTES=@@SQL_NOTES, SQL_NOTES=0 */;

--
-- Table structure for table `cart`
--

DROP TABLE IF EXISTS `cart`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `cart` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `user_id` bigint NOT NULL COMMENT '用户ID',
  `product_id` bigint NOT NULL COMMENT '商品ID',
  `product_name` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '商品名称',
  `product_image` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '商品图片',
  `price` decimal(10,2) DEFAULT NULL COMMENT '价格',
  `quantity` int DEFAULT '1' COMMENT '数量',
  `merchant_id` bigint DEFAULT NULL COMMENT '商家ID',
  `merchant_name` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '商家名称',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`) USING BTREE,
  UNIQUE KEY `uk_user_product` (`user_id`,`product_id`) USING BTREE,
  KEY `idx_user_id` (`user_id`) USING BTREE
) ENGINE=InnoDB AUTO_INCREMENT=42 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci ROW_FORMAT=DYNAMIC COMMENT='购物车表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `cart`
--

LOCK TABLES `cart` WRITE;
/*!40000 ALTER TABLE `cart` DISABLE KEYS */;
/*!40000 ALTER TABLE `cart` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `category`
--

DROP TABLE IF EXISTS `category`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `category` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `name` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '分类名称',
  `description` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '分类描述',
  `parent_id` bigint DEFAULT '0' COMMENT '父分类ID',
  `sort` int DEFAULT '0' COMMENT '排序',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`) USING BTREE,
  KEY `idx_parent_id` (`parent_id`) USING BTREE
) ENGINE=InnoDB AUTO_INCREMENT=10 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci ROW_FORMAT=DYNAMIC COMMENT='分类表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `category`
--

LOCK TABLES `category` WRITE;
/*!40000 ALTER TABLE `category` DISABLE KEYS */;
INSERT INTO `category` (`id`, `name`, `description`, `parent_id`, `sort`, `create_time`, `update_time`) VALUES (1,'宠物食品','各种宠物食品，零食，狗粮，猫粮等',0,1,'2026-01-18 14:06:21','2026-06-07 13:39:54'),(2,'宠物用品','宠物日常用品',0,2,'2026-01-18 14:06:21','2026-01-18 14:06:21'),(3,'宠物玩具','宠物玩具',0,3,'2026-01-18 14:06:21','2026-01-18 14:06:21'),(4,'宠物医疗','宠物医疗用品',0,4,'2026-01-18 14:06:21','2026-01-18 14:06:21'),(5,'狗粮','狗狗专用粮食',1,1,'2026-01-18 14:06:21','2026-01-18 14:06:21'),(6,'猫粮','猫咪专用粮食',1,2,'2026-01-18 14:06:21','2026-01-18 14:06:21'),(7,'狗窝','狗狗专用窝',2,1,'2026-01-18 14:06:21','2026-01-18 14:06:21'),(8,'猫砂','猫咪专用猫砂',2,2,'2026-01-18 14:06:21','2026-01-18 14:06:21');
/*!40000 ALTER TABLE `category` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `coupon`
--

DROP TABLE IF EXISTS `coupon`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `coupon` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `name` varchar(100) NOT NULL,
  `type` tinyint NOT NULL DEFAULT '1',
  `threshold` decimal(10,2) NOT NULL DEFAULT '0.00',
  `value` decimal(10,2) NOT NULL,
  `stock` int NOT NULL DEFAULT '100',
  `total` int NOT NULL DEFAULT '100',
  `status` tinyint NOT NULL DEFAULT '1',
  `start_time` datetime DEFAULT NULL,
  `end_time` datetime DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=3 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `coupon`
--

LOCK TABLES `coupon` WRITE;
/*!40000 ALTER TABLE `coupon` DISABLE KEYS */;
INSERT INTO `coupon` (`id`, `name`, `type`, `threshold`, `value`, `stock`, `total`, `status`, `start_time`, `end_time`, `create_time`, `update_time`) VALUES (1,'man100jian20',1,100.00,20.00,97,100,1,NULL,NULL,'2026-10-16 15:20:11','2026-11-14 20:32:39'),(2,'petday9zhe',2,50.00,0.90,49,50,1,NULL,NULL,'2026-10-16 15:20:11','2026-10-16 15:49:17');
/*!40000 ALTER TABLE `coupon` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `coupon_user`
--

DROP TABLE IF EXISTS `coupon_user`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `coupon_user` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `coupon_id` bigint NOT NULL,
  `user_id` bigint NOT NULL,
  `status` tinyint NOT NULL DEFAULT '0',
  `order_id` bigint DEFAULT NULL,
  `receive_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `use_time` datetime DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_coupon_user` (`coupon_id`,`user_id`),
  KEY `idx_coupon_user_id` (`user_id`)
) ENGINE=InnoDB AUTO_INCREMENT=5 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `coupon_user`
--

LOCK TABLES `coupon_user` WRITE;
/*!40000 ALTER TABLE `coupon_user` DISABLE KEYS */;
INSERT INTO `coupon_user` (`id`, `coupon_id`, `user_id`, `status`, `order_id`, `receive_time`, `use_time`, `create_time`, `update_time`) VALUES (1,1,12,1,38,'2026-10-16 15:20:27','2026-10-16 15:22:49','2026-10-16 15:20:27','2026-10-16 15:22:49'),(2,2,7,0,NULL,'2026-10-16 15:49:18',NULL,'2026-10-16 15:49:18','2026-10-16 15:49:18'),(3,1,7,1,52,'2026-10-16 15:49:21','2026-11-14 21:30:48','2026-10-16 15:49:21','2026-11-14 21:30:48'),(4,1,1,1,53,'2026-11-14 20:32:39','2026-11-14 21:27:34','2026-11-14 20:32:39','2026-11-14 21:27:34');
/*!40000 ALTER TABLE `coupon_user` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `order`
--

DROP TABLE IF EXISTS `order`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `order` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `order_no` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '订单号',
  `user_id` bigint NOT NULL COMMENT '用户ID',
  `merchant_id` bigint NOT NULL COMMENT '商家ID',
  `total_amount` decimal(10,2) NOT NULL COMMENT '总金额',
  `status` int DEFAULT '0' COMMENT '状态：0-待支付 1-待发货 2-待收货 3-已完成 4-已取消 5-退款中 6-已退款',
  `address` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '收货地址',
  `receiver_name` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '收货人姓名',
  `receiver_phone` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '收货人电话',
  `logistics_no` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '物流单号',
  `logistics_company` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '物流公司',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP,
  `pay_time` datetime DEFAULT NULL COMMENT '支付时间',
  `ship_time` datetime DEFAULT NULL COMMENT '发货时间',
  `receive_time` datetime DEFAULT NULL COMMENT '收货时间',
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `activity_id` bigint DEFAULT NULL COMMENT '秒杀活动ID（普通订单为NULL）',
  PRIMARY KEY (`id`) USING BTREE,
  UNIQUE KEY `order_no` (`order_no`) USING BTREE,
  UNIQUE KEY `uk_user_activity` (`user_id`,`activity_id`),
  KEY `idx_user_id` (`user_id`) USING BTREE,
  KEY `idx_merchant_id` (`merchant_id`) USING BTREE,
  KEY `idx_order_no` (`order_no`) USING BTREE,
  KEY `idx_status` (`status`) USING BTREE
) ENGINE=InnoDB AUTO_INCREMENT=79 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci ROW_FORMAT=DYNAMIC COMMENT='订单表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `order`
--

LOCK TABLES `order` WRITE;
/*!40000 ALTER TABLE `order` DISABLE KEYS */;
INSERT INTO `order` (`id`, `order_no`, `user_id`, `merchant_id`, `total_amount`, `status`, `address`, `receiver_name`, `receiver_phone`, `logistics_no`, `logistics_company`, `create_time`, `pay_time`, `ship_time`, `receive_time`, `update_time`) VALUES (3,'PT17687200864938AD228',3,2,1495.00,1,'河南省郑州市','张三','17388791',NULL,NULL,'2026-01-18 15:08:06','2026-01-18 15:08:07',NULL,NULL,'2026-01-18 15:08:07'),(4,'PT1768721590418C08769',4,2,318.00,3,'河南省郑州市','张三','1789737444','796456417445515','顺丰','2026-01-18 15:33:10','2026-01-18 15:33:11','2026-01-18 15:34:03','2026-01-18 15:34:12','2026-01-18 15:34:12'),(5,'PT1770078683322E5CCC4',1,2,50.00,3,'测试','张三','1738798754','112212123232323342','中通','2026-02-03 08:31:23','2026-02-03 08:31:24','2026-02-03 08:33:22','2026-02-03 08:33:30','2026-02-03 08:33:30'),(6,'PT1770079019882EECC8E',1,2,50.00,1,'测试','测试','4651231321',NULL,NULL,'2026-02-03 08:37:00','2026-02-03 08:37:00',NULL,NULL,'2026-02-03 08:37:00'),(7,'PT177019516977521A374',7,2,49.00,3,'信阳市吴河乡万安村','赵四','15436755478','123423513532','顺丰','2026-02-04 16:52:50','2026-02-04 16:52:50','2026-02-04 16:53:53','2026-02-04 16:54:01','2026-02-04 16:54:01'),(8,'PT1770211902961AF2234',7,2,159.00,3,'123','赵四','17685994569','12342qrtwaetr4356457','中通','2026-02-04 21:31:43','2026-02-04 21:31:43','2026-02-04 21:32:38','2026-02-04 21:32:47','2026-02-04 21:32:47'),(9,'PT17722662537598A0A64',7,2,384.00,3,'河南牧业经济学院英才校区','赵四','18790416261','1231hasdfyiu398','顺丰','2026-02-28 16:10:54','2026-02-28 16:10:54','2026-02-28 16:11:25','2026-02-28 16:11:36','2026-02-28 16:11:36'),(10,'PT1772269274625686B16',7,2,164.30,3,'河南牧业经济学院英才校区','123','123456','','','2026-02-28 17:01:15','2026-02-28 17:01:15','2026-02-28 17:04:18','2026-03-05 22:18:20','2026-03-05 22:18:20'),(11,'PT17727813099256DCE00',7,2,164.00,3,'信阳市吴河乡万安村','赵四','18790416263','123239546978ashjosadfi','京东','2026-03-06 15:15:10','2026-03-06 15:15:10','2026-03-06 15:16:02','2026-03-06 15:16:16','2026-03-06 15:16:16'),(12,'PT17727853799514E248C',7,2,16.80,3,'上海市浦东新区虹桥村','赵四','18790416263','1892472903523189sxahld','顺丰','2026-03-06 16:23:00','2026-03-06 16:23:00','2026-03-06 16:24:20','2026-03-06 16:24:27','2026-03-06 16:24:27'),(13,'PT17742649437468886D2',7,2,49.90,3,'上海路91号','赵四','19878699987','91919191','韵达','2026-03-23 19:22:24','2026-03-23 19:22:24','2026-03-23 19:22:47','2026-03-23 19:22:55','2026-05-14 13:01:25'),(14,'PT1774265309527F76609',7,2,18.80,6,'上海路91号','赵四','19191919191','917813','顺丰','2026-03-23 19:28:30','2026-03-23 19:28:30','2026-03-23 19:28:59','2026-03-23 19:29:11','2026-03-29 16:12:33'),(15,'PT177426610080254E6B4',7,2,18.80,6,'上海路91号','赵四','917813','918765','顺丰','2026-03-23 19:41:41','2026-03-23 19:41:41','2026-03-23 19:42:16','2026-03-23 19:42:26','2026-03-29 16:11:39'),(16,'PT1774266578234436AA9',7,2,18.80,6,'上海市','赵四','19187136969','91781369','韵达','2026-03-23 19:49:38','2026-03-23 19:49:39','2026-03-23 19:50:03','2026-03-23 19:50:10','2026-03-29 16:00:21'),(17,'PT1774268461154CB7C86',7,2,25.90,6,'上海市91路','赵四','18790416261','123','123','2026-03-23 20:21:01','2026-03-23 20:21:01','2026-03-23 20:21:35','2026-03-23 20:21:44','2026-03-29 15:59:30'),(18,'PT17746861776783C7E9A',7,2,16.80,1,'黄山市黄山路91号','赵四','19945611619',NULL,NULL,'2026-03-28 16:22:58','2026-03-28 16:22:58',NULL,NULL,'2026-03-28 16:22:58'),(19,'PT1774769421286967042',7,2,177.80,6,'上海市上海路91号','赵四','18976543897','测试','测试','2026-03-29 15:30:21','2026-03-29 15:30:22','2026-03-29 18:58:11','2026-03-29 19:01:52','2026-04-10 21:23:57'),(20,'PT17758253319829AE677',7,2,803.50,1,'123','赵四','789113',NULL,NULL,'2026-04-10 20:48:52','2026-04-10 20:48:52',NULL,NULL,'2026-04-10 20:48:52'),(21,'PT17758255343500C5594',7,2,586.00,1,'123','赵四','781391',NULL,NULL,'2026-04-10 20:52:14','2026-04-10 20:52:15',NULL,NULL,'2026-04-10 20:52:15'),(22,'PT177582584924298554A',7,2,145.50,1,'91路','赵四','19987697549',NULL,NULL,'2026-04-10 20:57:29','2026-04-10 20:57:30',NULL,NULL,'2026-04-10 20:57:30'),(23,'PT1775826381614A71D0C',7,2,29.90,1,'91路','赵四','917813',NULL,NULL,'2026-04-10 21:06:22','2026-04-10 21:06:30',NULL,NULL,'2026-04-10 21:06:30'),(24,'PT1775826910359BBCEEB',7,2,46.00,1,'91路','赵四','917813',NULL,NULL,'2026-04-10 21:15:10','2026-04-10 21:19:30',NULL,NULL,'2026-04-10 21:19:30'),(25,'PT1775827776942066F8E',7,2,271.00,4,'123','赵四','123',NULL,NULL,'2026-04-10 21:29:37',NULL,NULL,NULL,'2026-04-10 21:29:59'),(26,'PT1775827780949198EA5',7,2,271.00,4,'123','赵四','123',NULL,NULL,'2026-04-10 21:29:41',NULL,NULL,NULL,'2026-04-10 21:29:55'),(33,'PT17764101011204F3A88',12,2,16.00,3,'123','123','13800000000','','','2026-04-17 15:15:01','2026-04-17 15:15:15','2026-04-17 15:34:07','2026-04-17 15:34:21','2026-04-17 15:43:54'),(34,'PT17764175461649A1248',12,2,17.80,2,'123','123','123','','','2026-04-17 17:19:06','2026-04-17 17:19:10','2026-04-17 17:19:22',NULL,'2026-04-17 17:19:22'),(35,'PT1779189320646D68126',7,2,90.80,3,'测试','测试','测试','测试','测试','2026-05-19 19:15:21','2026-05-19 19:15:25','2026-05-19 19:16:47','2026-11-14 20:50:52','2026-11-14 20:50:52'),(36,'PT17791896290826F4845',7,2,161.50,3,'测试','测试','测试','测试','测试','2026-05-19 19:20:29','2026-05-19 19:20:33','2026-05-19 19:21:41','2026-11-14 20:50:50','2026-11-14 20:50:50'),(37,'PT17791898161847A1CD5',7,2,135.00,3,'测试','测试','测试','测试','测试','2026-05-19 19:23:36','2026-05-19 19:23:40','2026-05-19 19:24:38','2026-05-19 19:26:00','2026-05-19 19:26:00'),(38,'PT1792135281803728AC9',12,2,598.00,1,'test addr 1','tester','13800138000',NULL,NULL,'2026-10-16 15:21:22','2026-10-16 15:22:50',NULL,NULL,'2026-10-16 15:22:50'),(48,'PT17946600596232444F9',1,14,58.00,4,'上海市浦东新区测试路 1 号','测试收货人','13800000000',NULL,NULL,'2026-11-14 20:41:00',NULL,NULL,NULL,'2026-11-14 20:40:59'),(49,'PT17946602154098A9D1C',7,14,58.00,4,'上海市赵家村','赵四','12890008000',NULL,NULL,'2026-11-14 20:43:35',NULL,NULL,NULL,'2026-11-14 20:43:47'),(50,'PT17946604874746FFF7D',1,14,58.00,4,'上海市浦东新区测试路 1 号','测试收货人','13800000000',NULL,NULL,'2026-11-14 20:48:07',NULL,NULL,NULL,'2026-11-14 20:48:11'),(51,'PT179466061319341B9B6',7,14,58.00,4,'上海市赵家村','赵四','12890008000',NULL,NULL,'2026-11-14 20:50:13',NULL,NULL,NULL,'2026-11-14 20:50:23'),(52,'PT1794662215329A3E853',7,2,200.00,6,'上海市赵家村','赵四','12890008000','测试','测试','2026-11-14 21:16:55','2026-11-14 21:30:48','2026-11-14 21:31:38','2026-11-14 21:32:07','2026-11-14 21:33:01'),(53,'PT17946628543556B80D5',1,2,299.00,6,'上海市浦东新区测试路 1 号','测试收货人','13800000000',NULL,NULL,'2026-11-14 21:27:34','2026-11-14 21:27:34',NULL,NULL,'2026-11-14 21:27:35'),(54,'PT1794664349063D2F569',7,2,200.00,3,'上海市赵家村','赵四','12890008000','测试','测试','2026-11-14 21:52:29','2026-11-14 21:52:35','2026-11-14 21:53:03','2026-11-14 21:53:09','2026-11-14 21:53:09'),(55,'PT1794664867462FAD06D',1,2,299.00,3,'上海市测试路 1 号','测试','13800000000',NULL,NULL,'2026-11-14 22:01:07','2026-11-14 22:01:08',NULL,NULL,'2026-11-14 22:01:07'),(57,'PT17946649152278EAFFC',1,2,199.00,4,'测试路','测试','13800000000',NULL,NULL,'2026-11-14 22:01:55',NULL,NULL,NULL,'2026-11-14 22:01:55'),(58,'PT1794718482355AD0686',1,2,199.00,4,'上海市测试路 1 号','测试','13800000000',NULL,NULL,'2026-11-15 12:54:42',NULL,NULL,NULL,'2026-11-15 12:54:43'),(59,'PT17947185199086918A4',1,2,199.00,4,'测试路 1 号','测试','13800000000',NULL,NULL,'2026-11-15 12:55:20',NULL,NULL,NULL,'2026-11-15 12:55:19'),(60,'PT1794718530519B73FB8',1,2,199.00,4,'测试路 1 号','测试','13800000000',NULL,NULL,'2026-11-15 12:55:31',NULL,NULL,NULL,'2026-11-15 12:55:30'),(61,'PT1794718650206E41615',7,2,200.00,3,'上海市赵家村','赵四','12890008000','测试','测试','2026-11-15 12:57:30','2026-11-15 12:58:06','2026-11-15 13:00:06','2026-11-15 13:00:13','2026-11-15 13:00:13'),(62,'PT17947188985762EA5CE',7,2,100.00,3,'上海市赵家村','赵四','12890008000','测试','测试','2026-11-15 13:01:39','2026-11-15 13:02:23','2026-11-15 13:03:07','2026-11-15 13:03:15','2026-11-15 13:03:15'),(63,'PT17947191408349F82FC',7,2,100.00,3,'上海市赵家村','赵四','12890008000','测试','测试','2026-11-15 13:05:41','2026-11-15 13:06:10','2026-11-15 13:06:38','2026-11-15 13:06:52','2026-11-15 13:06:52'),(66,'PT179472447155751ABF2',1,14,29.00,4,'测试路','测试','13800000000',NULL,NULL,'2026-11-15 14:34:32',NULL,NULL,NULL,'2026-11-15 14:34:31'),(67,'PT1794724477466483C5C',1,14,29.00,4,'测试路','测试','13800000000',NULL,NULL,'2026-11-15 14:34:37',NULL,NULL,NULL,'2026-11-15 14:34:37'),(77,'PT17947258348571412CD',7,2,100.00,6,'上海市赵家村','赵四','12890008000','测试','测试','2026-11-15 14:57:15','2026-11-15 14:57:47','2026-11-15 14:58:21','2026-11-15 14:58:27','2026-11-15 14:58:49'),(78,'PT179472749526726B842',7,2,99600.00,3,'上海市赵家村','赵四','12890008000','测试','测试','2026-11-15 15:24:55','2026-11-15 15:25:34','2026-11-15 15:25:59','2026-11-15 15:26:06','2026-11-15 15:26:06');
/*!40000 ALTER TABLE `order` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `order_item`
--

DROP TABLE IF EXISTS `order_item`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `order_item` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `order_id` bigint NOT NULL COMMENT '订单ID',
  `order_no` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '订单号',
  `product_id` bigint NOT NULL COMMENT '商品ID',
  `product_name` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '商品名称',
  `product_image` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '商品图片',
  `price` decimal(10,2) DEFAULT NULL COMMENT '价格',
  `quantity` int DEFAULT NULL COMMENT '数量',
  `subtotal` decimal(10,2) DEFAULT NULL COMMENT '小计',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`) USING BTREE,
  KEY `idx_order_id` (`order_id`) USING BTREE,
  KEY `idx_order_no` (`order_no`) USING BTREE
) ENGINE=InnoDB AUTO_INCREMENT=88 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci ROW_FORMAT=DYNAMIC COMMENT='订单项表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `order_item`
--

LOCK TABLES `order_item` WRITE;
/*!40000 ALTER TABLE `order_item` DISABLE KEYS */;
INSERT INTO `order_item` (`id`, `order_id`, `order_no`, `product_id`, `product_name`, `product_image`, `price`, `quantity`, `subtotal`, `create_time`) VALUES (1,3,'PT17687200864938AD228',1,'优质狗粮 10kg','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/d5f8ff6e-87d6-4bce-b6cf-5ed9f108bff0.jpg',299.00,5,1495.00,'2026-01-18 15:08:06'),(2,4,'PT1768721590418C08769',3,'舒适狗窝','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/fc31b948-a7ed-4069-a01e-efd4c7f69782.jpg',159.00,2,318.00,'2026-01-18 15:33:10'),(3,5,'PT1770078683322E5CCC4',5,'测试','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/cfff5808-6ac9-4335-a028-446c9c0a4761.jpg',50.00,1,50.00,'2026-02-03 08:31:23'),(4,6,'PT1770079019882EECC8E',5,'测试','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/cfff5808-6ac9-4335-a028-446c9c0a4761.jpg',50.00,1,50.00,'2026-02-03 08:37:00'),(5,7,'PT177019516977521A374',4,'膨润土猫砂 10L','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/039bd1c0-b5b5-4fb9-9fb1-1475ca0ac5dc.jpg',49.00,1,49.00,'2026-02-04 16:52:50'),(6,8,'PT1770211902961AF2234',3,'舒适狗窝','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/fc31b948-a7ed-4069-a01e-efd4c7f69782.jpg',159.00,1,159.00,'2026-02-04 21:31:43'),(7,9,'PT17722662537598A0A64',37,'皇家猫粮 美短成猫粮 ASA31 通用粮 12月以上 2KG','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/abcbe73c-d119-433c-bc41-b4f8d398f30e.png',164.00,2,328.00,'2026-02-28 16:10:54'),(8,9,'PT17722662537598A0A64',32,'猫狗泪痕口服液','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/9842cfc8-e17b-4b91-8bf3-4af94f7410f1.png',56.00,1,56.00,'2026-02-28 16:10:54'),(9,10,'PT1772269274625686B16',39,'全能优选成猫粮肠道舒适型调理粮2Kg猫咪主食粮','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/b4cb33e0-92db-493f-91d3-3adc8242a1f5.png',145.50,1,145.50,'2026-02-28 17:01:15'),(10,10,'PT1772269274625686B16',40,'猫砂膨润土无尘除臭','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/9de22485-7ed6-49d8-9523-a835b1ca0b25.png',18.80,1,18.80,'2026-02-28 17:01:15'),(11,11,'PT17727813099256DCE00',37,'皇家猫粮 美短成猫粮 ASA31 通用粮 12月以上 2KG','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/abcbe73c-d119-433c-bc41-b4f8d398f30e.png',164.00,1,164.00,'2026-03-06 15:15:10'),(12,12,'PT17727853799514E248C',42,'无花果豆腐混合猫砂','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/62546362-e1b4-45e3-8da9-85cac28f6f0e.png',16.80,1,16.80,'2026-03-06 16:23:00'),(13,13,'PT17742649437468886D2',38,'鲜肉双拼猫粮','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/f9276034-fa3c-4d3f-8f3b-6f0c91573866.png',49.90,1,49.90,'2026-03-23 19:22:24'),(14,14,'PT1774265309527F76609',40,'猫砂膨润土无尘除臭','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/9de22485-7ed6-49d8-9523-a835b1ca0b25.png',18.80,1,18.80,'2026-03-23 19:28:30'),(15,15,'PT177426610080254E6B4',40,'猫砂膨润土无尘除臭','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/9de22485-7ed6-49d8-9523-a835b1ca0b25.png',18.80,1,18.80,'2026-03-23 19:41:41'),(16,16,'PT1774266578234436AA9',40,'猫砂膨润土无尘除臭','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/9de22485-7ed6-49d8-9523-a835b1ca0b25.png',18.80,1,18.80,'2026-03-23 19:49:38'),(17,17,'PT1774268461154CB7C86',41,'木薯猫砂不沾底强吸水','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/29f69f61-f6ad-46f1-bcc4-1c43daf730c2.png',25.90,1,25.90,'2026-03-23 20:21:01'),(18,18,'PT17746861776783C7E9A',42,'无花果豆腐混合猫砂','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/62546362-e1b4-45e3-8da9-85cac28f6f0e.png',16.80,1,16.80,'2026-03-28 16:22:58'),(19,19,'PT1774769421286967042',3,'舒适狗窝','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/35146308-725b-4893-ad7a-a3effc2a7889.png',159.00,1,159.00,'2026-03-29 15:30:21'),(20,19,'PT1774769421286967042',40,'猫砂膨润土无尘除臭','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/9de22485-7ed6-49d8-9523-a835b1ca0b25.png',18.80,1,18.80,'2026-03-29 15:30:21'),(21,20,'PT17758253319829AE677',8,'大中型犬成犬狗粮15kg','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/1daa8535-84a9-49db-a3b7-20a3aa76ddf9.jpg',586.00,1,586.00,'2026-04-10 20:48:52'),(22,20,'PT17758253319829AE677',39,'全能优选成猫粮肠道舒适型调理粮2Kg猫咪主食粮','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/b4cb33e0-92db-493f-91d3-3adc8242a1f5.png',145.50,1,145.50,'2026-04-10 20:48:52'),(23,20,'PT17758253319829AE677',19,'宠物磨牙棒','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/880f880a-d70e-414d-9ea0-e9739de2ab79.png',72.00,1,72.00,'2026-04-10 20:48:52'),(24,21,'PT17758255343500C5594',8,'大中型犬成犬狗粮15kg','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/1daa8535-84a9-49db-a3b7-20a3aa76ddf9.jpg',586.00,1,586.00,'2026-04-10 20:52:14'),(25,22,'PT177582584924298554A',39,'全能优选成猫粮肠道舒适型调理粮2Kg猫咪主食粮','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/b4cb33e0-92db-493f-91d3-3adc8242a1f5.png',145.50,1,145.50,'2026-04-10 20:57:29'),(26,23,'PT1775826381614A71D0C',35,'猫咪洗耳液','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/71d049c4-ff1a-463e-ab7a-1669b1ee3007.png',29.90,1,29.90,'2026-04-10 21:06:22'),(27,24,'PT1775826910359BBCEEB',10,'德牧专用狗粮','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/3ece7fae-fe6d-44de-b8ae-fc256f5d6d3b.jpg',46.00,1,46.00,'2026-04-10 21:15:10'),(28,25,'PT1775827776942066F8E',2,'进口猫粮 5kg','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/67070844-b180-425b-a46c-f0262329ad5e.png',199.00,1,199.00,'2026-04-10 21:29:37'),(29,25,'PT1775827776942066F8E',19,'宠物磨牙棒','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/880f880a-d70e-414d-9ea0-e9739de2ab79.png',72.00,1,72.00,'2026-04-10 21:29:37'),(30,26,'PT1775827780949198EA5',2,'进口猫粮 5kg','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/67070844-b180-425b-a46c-f0262329ad5e.png',199.00,1,199.00,'2026-04-10 21:29:41'),(31,26,'PT1775827780949198EA5',19,'宠物磨牙棒','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/880f880a-d70e-414d-9ea0-e9739de2ab79.png',72.00,1,72.00,'2026-04-10 21:29:41'),(32,27,'PT1775827847074F0FB10',29,'猫抓柱仙人掌立式猫抓','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/c7ad3d6a-c00d-476f-871b-ce8cd1821cc5.png',40.00,1,40.00,'2026-04-10 21:30:47'),(33,28,'PT177640943745839AB9A',40,'猫砂膨润土无尘除臭','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/9de22485-7ed6-49d8-9523-a835b1ca0b25.png',18.80,1,18.80,'2026-04-17 15:03:57'),(34,28,'PT177640943745839AB9A',7,'自制狗粮','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/d76bb68d-2478-433b-aab2-8eab5bfd31d7.jpg',48.00,1,48.00,'2026-04-17 15:03:57'),(35,29,'PT177640956128614F3D2',30,'小型犬猫咪碗','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/d6f721fc-6890-465a-acf3-de75b7e1152c.png',16.00,1,16.00,'2026-04-17 15:06:01'),(36,30,'PT17764095641920A1A05',30,'小型犬猫咪碗','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/d6f721fc-6890-465a-acf3-de75b7e1152c.png',16.00,1,16.00,'2026-04-17 15:06:04'),(37,31,'PT177640956673796F217',30,'小型犬猫咪碗','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/d6f721fc-6890-465a-acf3-de75b7e1152c.png',16.00,1,16.00,'2026-04-17 15:06:07'),(38,32,'PT1776409757321403C99',29,'猫抓柱仙人掌立式猫抓','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/c7ad3d6a-c00d-476f-871b-ce8cd1821cc5.png',40.00,1,40.00,'2026-04-17 15:09:17'),(39,33,'PT17764101011204F3A88',30,'小型犬猫咪碗','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/d6f721fc-6890-465a-acf3-de75b7e1152c.png',16.00,1,16.00,'2026-04-17 15:15:01'),(40,34,'PT17764175461649A1248',33,'狗狗玩具耐咬磨牙球','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/49a4ec96-e5ed-4a99-9a53-8b43f6cc26e0.png',17.80,1,17.80,'2026-04-17 17:19:06'),(41,35,'PT1779189320646D68126',32,'猫狗泪痕口服液','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/9842cfc8-e17b-4b91-8bf3-4af94f7410f1.png',56.00,1,56.00,'2026-05-19 19:15:21'),(42,35,'PT1779189320646D68126',26,'猫罐头24罐整箱85g罐12罐营养猫咪主食','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/cfc1d6ed-c0db-46da-8198-b30ee1158fac.png',34.80,1,34.80,'2026-05-19 19:15:21'),(43,36,'PT17791896290826F4845',39,'全能优选成猫粮肠道舒适型调理粮2Kg猫咪主食粮','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/b4cb33e0-92db-493f-91d3-3adc8242a1f5.png',145.50,1,145.50,'2026-05-19 19:20:29'),(44,36,'PT17791896290826F4845',30,'小型犬猫咪碗','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/d6f721fc-6890-465a-acf3-de75b7e1152c.png',16.00,1,16.00,'2026-05-19 19:20:29'),(45,37,'PT17791898161847A1CD5',24,'泰国进口 猫罐头85g*24罐 (汤汁型)','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/7b37934d-491d-40c1-a9d0-c30bb59a6e8f.png',95.00,1,95.00,'2026-05-19 19:23:36'),(46,37,'PT17791898161847A1CD5',29,'猫抓柱仙人掌立式猫抓','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/c7ad3d6a-c00d-476f-871b-ce8cd1821cc5.png',40.00,1,40.00,'2026-05-19 19:23:36'),(47,38,'PT1792135281803728AC9',1,'优质狗粮 10kg','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/b631cece-76b2-4d1b-ae9f-d24b061542ee.png',299.00,2,598.00,'2026-10-16 15:21:22'),(57,48,'PT17946600596232444F9',161,'低尘膨润土猫砂','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/7f60ccad-55de-4fcf-be03-352cf97f315a.png',29.00,2,58.00,'2026-11-14 20:41:00'),(58,49,'PT17946602154098A9D1C',161,'低尘膨润土猫砂','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/7f60ccad-55de-4fcf-be03-352cf97f315a.png',29.00,2,58.00,'2026-11-14 20:43:35'),(59,50,'PT17946604874746FFF7D',161,'低尘膨润土猫砂','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/7f60ccad-55de-4fcf-be03-352cf97f315a.png',29.00,2,58.00,'2026-11-14 20:48:07'),(60,51,'PT179466061319341B9B6',161,'低尘膨润土猫砂','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/7f60ccad-55de-4fcf-be03-352cf97f315a.png',29.00,2,58.00,'2026-11-14 20:50:13'),(61,52,'PT1794662215329A3E853',171,'洛瑟拉的袜子','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/cb7577b4-b71e-45a4-bc75-a8a7bf2c48ff.png',200.00,1,200.00,'2026-11-14 21:16:55'),(62,53,'PT17946628543556B80D5',1,'优质狗粮 10kg','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/b631cece-76b2-4d1b-ae9f-d24b061542ee.png',299.00,1,299.00,'2026-11-14 21:27:34'),(63,54,'PT1794664349063D2F569',171,'洛瑟拉的袜子','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/cb7577b4-b71e-45a4-bc75-a8a7bf2c48ff.png',200.00,1,200.00,'2026-11-14 21:52:29'),(64,55,'PT1794664867462FAD06D',1,'优质狗粮 10kg','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/b631cece-76b2-4d1b-ae9f-d24b061542ee.png',299.00,1,299.00,'2026-11-14 22:01:07'),(66,57,'PT17946649152278EAFFC',2,'进口猫粮 5kg','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/67070844-b180-425b-a46c-f0262329ad5e.png',199.00,1,199.00,'2026-11-14 22:01:55'),(67,58,'PT1794718482355AD0686',2,'进口猫粮 5kg','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/67070844-b180-425b-a46c-f0262329ad5e.png',199.00,1,199.00,'2026-11-15 12:54:42'),(68,59,'PT17947185199086918A4',2,'进口猫粮 5kg','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/67070844-b180-425b-a46c-f0262329ad5e.png',199.00,1,199.00,'2026-11-15 12:55:20'),(69,60,'PT1794718530519B73FB8',2,'进口猫粮 5kg','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/67070844-b180-425b-a46c-f0262329ad5e.png',199.00,1,199.00,'2026-11-15 12:55:31'),(70,61,'PT1794718650206E41615',171,'洛瑟拉的袜子','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/cb7577b4-b71e-45a4-bc75-a8a7bf2c48ff.png',200.00,1,200.00,'2026-11-15 12:57:30'),(71,62,'PT17947188985762EA5CE',170,'清宵的袜子','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/d786cd33-80e3-47c9-8b13-bbde18726be1.png',100.00,1,100.00,'2026-11-15 13:01:39'),(72,63,'PT17947191408349F82FC',170,'清宵的袜子','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/d786cd33-80e3-47c9-8b13-bbde18726be1.png',100.00,1,100.00,'2026-11-15 13:05:41'),(75,66,'PT179472447155751ABF2',161,'低尘膨润土猫砂','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/7f60ccad-55de-4fcf-be03-352cf97f315a.png',29.00,1,29.00,'2026-11-15 14:34:32'),(76,67,'PT1794724477466483C5C',161,'低尘膨润土猫砂','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/7f60ccad-55de-4fcf-be03-352cf97f315a.png',29.00,1,29.00,'2026-11-15 14:34:37'),(86,77,'PT17947258348571412CD',170,'清宵的袜子','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/d786cd33-80e3-47c9-8b13-bbde18726be1.png',100.00,1,100.00,'2026-11-15 14:57:15'),(87,78,'PT179472749526726B842',172,'清宵师尊的指导','https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/7ffe2a05-b2ab-4b09-8a24-78aca9b6060c.png',99600.00,1,99600.00,'2026-11-15 15:24:55');
/*!40000 ALTER TABLE `order_item` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `payment`
--

DROP TABLE IF EXISTS `payment`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `payment` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `payment_no` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '支付单号',
  `trade_no` varchar(64) DEFAULT NULL COMMENT '第三方交易号（支付宝 trade_no）',
  `order_id` bigint NOT NULL COMMENT '订单ID',
  `order_no` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '订单号',
  `amount` decimal(10,2) NOT NULL COMMENT '支付金额',
  `payment_method` int DEFAULT NULL COMMENT '支付方式：1-支付宝 2-微信 3-银行卡',
  `status` int DEFAULT '0' COMMENT '状态：0-未支付 1-已支付 2-已退款',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP,
  `pay_time` datetime DEFAULT NULL COMMENT '支付时间',
  `notify_time` datetime DEFAULT NULL COMMENT '回调到达时间',
  PRIMARY KEY (`id`) USING BTREE,
  UNIQUE KEY `payment_no` (`payment_no`) USING BTREE,
  UNIQUE KEY `uk_order_id` (`order_id`),
  UNIQUE KEY `uk_trade_no` (`trade_no`),
  KEY `idx_order_id` (`order_id`) USING BTREE,
  KEY `idx_payment_no` (`payment_no`) USING BTREE
) ENGINE=InnoDB AUTO_INCREMENT=56 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci ROW_FORMAT=DYNAMIC COMMENT='支付表';
/*!40101 SET character_set_client = @saved_cs_client */;

-- 秒杀（P1~P3）：活动、死信、对账
DROP TABLE IF EXISTS `seckill_activity`;
CREATE TABLE `seckill_activity` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `product_id` bigint NOT NULL COMMENT '秒杀商品ID',
  `stock` int NOT NULL COMMENT '活动库存',
  `seckill_price` decimal(10,2) DEFAULT NULL COMMENT '秒杀价（NULL=按原价）',
  `start_time` datetime NOT NULL,
  `end_time` datetime NOT NULL,
  `status` tinyint DEFAULT '0' COMMENT '0未开始 1进行中 2已结束',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='秒杀活动';

DROP TABLE IF EXISTS `seckill_dlq`;
CREATE TABLE `seckill_dlq` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `activity_id` bigint NOT NULL,
  `user_id` bigint NOT NULL,
  `message_id` varchar(64) NOT NULL,
  `reason` varchar(255) NOT NULL,
  `retry_count` int DEFAULT '0',
  `status` tinyint DEFAULT '0' COMMENT '0待处理 1已人工处理 2已重试成功',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP,
  `handle_time` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_msg` (`message_id`),
  KEY `idx_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='秒杀死信队列';

DROP TABLE IF EXISTS `seckill_reconcile`;
CREATE TABLE `seckill_reconcile` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `activity_id` bigint NOT NULL,
  `redis_stock` int NOT NULL,
  `db_orders` int NOT NULL,
  `db_stock` int NOT NULL,
  `expected_stock` int NOT NULL,
  `diff` int NOT NULL,
  `status` tinyint DEFAULT '0' COMMENT '0待处理 1已修复 2已忽略',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_activity` (`activity_id`),
  KEY `idx_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='秒杀对账差异';

--
-- Dumping data for table `payment`
--

LOCK TABLES `payment` WRITE;
/*!40000 ALTER TABLE `payment` DISABLE KEYS */;
INSERT INTO `payment` (`id`, `payment_no`, `trade_no`, `order_id`, `order_no`, `amount`, `payment_method`, `status`, `create_time`, `pay_time`, `notify_time`) VALUES (1,'PAY1768720086869',NULL,3,'PT17687200864938AD228',1495.00,1,1,'2026-01-18 15:08:07','2026-01-18 15:08:07',NULL),(2,'PAY1768721590766',NULL,4,'PT1768721590418C08769',318.00,1,1,'2026-01-18 15:33:11','2026-01-18 15:33:11',NULL),(3,'PAY1770078683538',NULL,5,'PT1770078683322E5CCC4',50.00,4,1,'2026-02-03 08:31:24','2026-02-03 08:31:24',NULL),(4,'PAY1770079020146',NULL,6,'PT1770079019882EECC8E',50.00,1,1,'2026-02-03 08:37:00','2026-02-03 08:37:00',NULL),(5,'PAY1770195170042',NULL,7,'PT177019516977521A374',49.00,4,1,'2026-02-04 16:52:50','2026-02-04 16:52:50',NULL),(6,'PAY1770211903303',NULL,8,'PT1770211902961AF2234',159.00,4,1,'2026-02-04 21:31:43','2026-02-04 21:31:43',NULL),(7,'PAY1772266254108',NULL,9,'PT17722662537598A0A64',384.00,4,1,'2026-02-28 16:10:54','2026-02-28 16:10:54',NULL),(8,'PAY1772269275009',NULL,10,'PT1772269274625686B16',164.30,4,1,'2026-02-28 17:01:15','2026-02-28 17:01:15',NULL),(9,'PAY1772781310274',NULL,11,'PT17727813099256DCE00',164.00,4,1,'2026-03-06 15:15:10','2026-03-06 15:15:10',NULL),(10,'PAY1772785380184',NULL,12,'PT17727853799514E248C',16.80,4,1,'2026-03-06 16:23:00','2026-03-06 16:23:00',NULL),(11,'PAY1774264944003',NULL,13,'PT17742649437468886D2',49.90,4,1,'2026-03-23 19:22:24','2026-03-23 19:22:24',NULL),(12,'PAY1774265309803',NULL,14,'PT1774265309527F76609',18.80,4,2,'2026-03-23 19:28:30','2026-03-23 19:28:30',NULL),(13,'PAY1774266101078',NULL,15,'PT177426610080254E6B4',18.80,4,2,'2026-03-23 19:41:41','2026-03-23 19:41:41',NULL),(14,'PAY1774266578517',NULL,16,'PT1774266578234436AA9',18.80,4,2,'2026-03-23 19:49:39','2026-03-23 19:49:39',NULL),(15,'PAY1774268461424',NULL,17,'PT1774268461154CB7C86',25.90,4,2,'2026-03-23 20:21:01','2026-03-23 20:21:01',NULL),(16,'PAY1774686177883',NULL,18,'PT17746861776783C7E9A',16.80,4,1,'2026-03-28 16:22:58','2026-03-28 16:22:58',NULL),(17,'PAY1774769421531',NULL,19,'PT1774769421286967042',177.80,4,2,'2026-03-29 15:30:22','2026-03-29 15:30:22',NULL),(18,'PAY1775825332248',NULL,20,'PT17758253319829AE677',803.50,4,1,'2026-04-10 20:48:52','2026-04-10 20:48:52',NULL),(19,'PAY1775825534700',NULL,21,'PT17758255343500C5594',586.00,4,1,'2026-04-10 20:52:15','2026-04-10 20:52:15',NULL),(20,'PAY1775825849510',NULL,22,'PT177582584924298554A',145.50,4,1,'2026-04-10 20:57:30','2026-04-10 20:57:30',NULL),(21,'PAY1775826390018',NULL,23,'PT1775826381614A71D0C',29.90,4,1,'2026-04-10 21:06:30','2026-04-10 21:06:30',NULL),(22,'PAY1775827170166',NULL,24,'PT1775826910359BBCEEB',46.00,4,1,'2026-04-10 21:19:30','2026-04-10 21:19:30',NULL),(23,'PAY1775827856258',NULL,27,'PT1775827847074F0FB10',40.00,4,2,'2026-04-10 21:30:56','2026-04-10 21:30:56',NULL),(24,'PAY1776409470938',NULL,28,'PT177640943745839AB9A',66.80,4,1,'2026-04-17 15:04:31','2026-04-17 15:04:31',NULL),(25,'PAY1776409609669',NULL,30,'PT17764095641920A1A05',16.00,4,1,'2026-04-17 15:06:50','2026-04-17 15:06:50',NULL),(26,'PAY1776409768703',NULL,32,'PT1776409757321403C99',40.00,4,1,'2026-04-17 15:09:29','2026-04-17 15:09:29',NULL),(27,'PAY1776410115187',NULL,33,'PT17764101011204F3A88',16.00,4,1,'2026-04-17 15:15:15','2026-04-17 15:15:15',NULL),(28,'PAY1776417549577',NULL,34,'PT17764175461649A1248',17.80,4,1,'2026-04-17 17:19:10','2026-04-17 17:19:10',NULL),(29,'PAY1779189324912',NULL,35,'PT1779189320646D68126',90.80,4,1,'2026-05-19 19:15:25','2026-05-19 19:15:25',NULL),(30,'PAY1779189633281',NULL,36,'PT17791896290826F4845',161.50,4,1,'2026-05-19 19:20:33','2026-05-19 19:20:33',NULL),(31,'PAY1779189820117',NULL,37,'PT17791898161847A1CD5',135.00,4,1,'2026-05-19 19:23:40','2026-05-19 19:23:40',NULL),(32,'PAY1792135369815',NULL,38,'PT1792135281803728AC9',578.00,4,1,'2026-10-16 15:22:50','2026-10-16 15:22:50',NULL),(33,'PAY1794662854466',NULL,53,'PT17946628543556B80D5',279.00,4,2,'2026-11-14 21:27:34','2026-11-14 21:27:34',NULL),(34,'PAY1794663048104',NULL,52,'PT1794662215329A3E853',180.00,4,2,'2026-11-14 21:30:48','2026-11-14 21:30:48',NULL),(35,'PAY1794664355320',NULL,54,'PT1794664349063D2F569',200.00,4,1,'2026-11-14 21:52:35','2026-11-14 21:52:35',NULL),(36,'PAY1794664867536',NULL,55,'PT1794664867462FAD06D',299.00,4,1,'2026-11-14 22:01:08','2026-11-14 22:01:08',NULL),(38,'PAYPT1794718482355AD0686',NULL,58,'PT1794718482355AD0686',199.00,1,0,'2026-11-15 12:54:42',NULL,NULL),(39,'PAYPT17947185199086918A4',NULL,59,'PT17947185199086918A4',199.00,1,0,'2026-11-15 12:55:20',NULL,NULL),(40,'PAYPT1794718530519B73FB8',NULL,60,'PT1794718530519B73FB8',199.00,1,0,'2026-11-15 12:55:31',NULL,NULL),(41,'PAYPT1794718650206E41615','2026111522001486270509775363',61,'PT1794718650206E41615',200.00,1,1,'2026-11-15 12:57:30','2026-11-15 12:58:06','2026-11-15 12:58:06'),(42,'PAYPT17947188985762EA5CE','2026111522001486270509776952',62,'PT17947188985762EA5CE',100.00,1,1,'2026-11-15 13:01:39','2026-11-15 13:02:23','2026-11-15 13:02:23'),(43,'PAYPT17947191408349F82FC','2026111522001486270509775364',63,'PT17947191408349F82FC',100.00,1,1,'2026-11-15 13:05:41','2026-11-15 13:06:10','2026-11-15 13:06:10'),(54,'PAYPT17947258348571412CD','2026111522001486270509776953',77,'PT17947258348571412CD',100.00,1,2,'2026-11-15 14:57:15','2026-11-15 14:57:47','2026-11-15 14:57:47'),(55,'PAYPT179472749526726B842','2026111522001486270509778206',78,'PT179472749526726B842',99600.00,1,1,'2026-11-15 15:24:56','2026-11-15 15:25:34','2026-11-15 15:25:34');
/*!40000 ALTER TABLE `payment` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `payment_anomaly`
--

DROP TABLE IF EXISTS `payment_anomaly`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `payment_anomaly` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `order_no` varchar(50) NOT NULL COMMENT '订单号',
  `trade_no` varchar(64) DEFAULT NULL COMMENT '支付宝交易号',
  `amount` decimal(10,2) NOT NULL COMMENT '金额',
  `reason` varchar(100) NOT NULL COMMENT '异常原因',
  `auto_refunded` tinyint DEFAULT '0' COMMENT '是否已自动原路退款',
  `handled` tinyint DEFAULT '0' COMMENT '是否已处理(0否1是)',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP,
  `handle_time` datetime DEFAULT NULL,
  `remark` varchar(255) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_trade` (`trade_no`),
  KEY `idx_order_no` (`order_no`)
) ENGINE=InnoDB AUTO_INCREMENT=2 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='支付异常流水（需人工核对）';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `notification`
--

DROP TABLE IF EXISTS `notification`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `notification` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT,
  `user_id` bigint NOT NULL COMMENT '接收人（商家也是 user）',
  `type` varchar(32) NOT NULL COMMENT 'ORDER_PAID_TO_MERCHANT 等事件类型',
  `title` varchar(100) NOT NULL,
  `content` varchar(500) NOT NULL,
  `biz_type` varchar(16) DEFAULT NULL COMMENT 'order/review/recharge',
  `biz_id` bigint DEFAULT NULL COMMENT '点进去跳转用',
  `event_id` varchar(64) NOT NULL COMMENT '幂等键：类型:业务ID（AI额度带日期）',
  `is_read` tinyint NOT NULL DEFAULT '0',
  `read_at` datetime DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_event_user` (`event_id`,`user_id`),
  KEY `idx_user_read_time` (`user_id`,`is_read`,`create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='站内信（docs/trade/in-site-notification-v1.md）';
/*!40101 SET character_set_client = @saved_cs_client */;


--
-- Table structure for table `announcement`
--

DROP TABLE IF EXISTS `announcement`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `announcement` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `title` varchar(100) NOT NULL,
  `content` varchar(1000) NOT NULL,
  `target_role` int DEFAULT NULL COMMENT 'NULL=所有人，0 买家，1 商家，2 管理员',
  `publish_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `expire_time` datetime DEFAULT NULL,
  `status` tinyint NOT NULL DEFAULT '1' COMMENT '1 发布 / 0 下线',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_publish` (`status`,`publish_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='系统公告（docs/trade/in-site-notification-v1.md §9）';
/*!40101 SET character_set_client = @saved_cs_client */;


--
-- Table structure for table `announcement_read`
--

DROP TABLE IF EXISTS `announcement_read`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `announcement_read` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `announcement_id` bigint NOT NULL,
  `user_id` bigint NOT NULL,
  `read_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_ann_user` (`announcement_id`,`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='公告已读（只记谁读过，不给每人复制公告）';
/*!40101 SET character_set_client = @saved_cs_client */;


--
-- Dumping data for table `payment_anomaly`
--

LOCK TABLES `payment_anomaly` WRITE;
/*!40000 ALTER TABLE `payment_anomaly` DISABLE KEYS */;
/*!40000 ALTER TABLE `payment_anomaly` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `pet_profile`
--

DROP TABLE IF EXISTS `pet_profile`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `pet_profile` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `user_id` bigint NOT NULL COMMENT '用户ID',
  `name` varchar(50) DEFAULT NULL COMMENT '宠物名字',
  `pet_type` varchar(20) NOT NULL COMMENT '宠物类型(dog/cat/bird/other)',
  `breed` varchar(50) DEFAULT '' COMMENT '品种',
  `age_months` int DEFAULT '0' COMMENT '年龄（月）',
  `weight_kg` decimal(5,2) DEFAULT '0.00' COMMENT '体重(kg)',
  `notes` text COMMENT '备注',
  `is_primary` tinyint DEFAULT '0' COMMENT '是否主要宠物(0否1是)',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_user_name` (`user_id`,`name`),
  KEY `idx_user_id` (`user_id`)
) ENGINE=InnoDB AUTO_INCREMENT=12 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='宠物档案';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `pet_profile`
--

LOCK TABLES `pet_profile` WRITE;
/*!40000 ALTER TABLE `pet_profile` DISABLE KEYS */;
INSERT INTO `pet_profile` (`id`, `user_id`, `name`, `pet_type`, `breed`, `age_months`, `weight_kg`, `notes`, `is_primary`, `create_time`, `update_time`) VALUES (1,7,'包包','dog','金毛',10,23.70,'龙虾过敏',1,'2026-10-14 20:51:21','2026-11-14 21:01:19'),(5,7,'小金','fish','金鱼',0,0.20,'这条鱼比较脆弱',0,'2026-11-14 21:02:51','2026-11-14 21:02:51'),(11,7,'小白','cat','布偶',13,10.00,'易呕吐',0,'2026-11-15 14:30:05','2026-11-15 14:30:05');
/*!40000 ALTER TABLE `pet_profile` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `product`
--

DROP TABLE IF EXISTS `product`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `product` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `name` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '商品名称',
  `description` text CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci COMMENT '商品描述',
  `price` decimal(10,2) NOT NULL COMMENT '价格',
  `stock` int DEFAULT '0' COMMENT '库存',
  `image` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '商品图片',
  `category_id` bigint DEFAULT NULL COMMENT '分类ID',
  `merchant_id` bigint NOT NULL COMMENT '商家ID',
  `status` int DEFAULT '1' COMMENT '状态：0-下架 1-上架',
  `sales` int DEFAULT '0' COMMENT '销量',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`) USING BTREE,
  KEY `idx_category_id` (`category_id`) USING BTREE,
  KEY `idx_merchant_id` (`merchant_id`) USING BTREE,
  KEY `idx_status` (`status`) USING BTREE
) ENGINE=InnoDB AUTO_INCREMENT=173 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci ROW_FORMAT=DYNAMIC COMMENT='商品表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `product`
--

LOCK TABLES `product` WRITE;
/*!40000 ALTER TABLE `product` DISABLE KEYS */;
INSERT INTO `product` (`id`, `name`, `description`, `price`, `stock`, `image`, `category_id`, `merchant_id`, `status`, `sales`, `create_time`, `update_time`) VALUES (1,'优质狗粮 10kg','入门款成犬主粮，鸡肉配糙米的基础组合，胜在稳定和性价比。\n· 配方干净，没有花哨添加，换粮期不容易闹肚子\n· 颗粒偏大，中大型犬吃起来不费劲，也逼着它多嚼两口\n· 10kg 一袋够一只中型犬吃一个月左右，囤粮党友好\n适用：1 岁以上成犬｜规格：10kg/袋\n提示：换粮请按 7 天过渡，开封后密封避光保存。',299.00,92,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/b631cece-76b2-4d1b-ae9f-d24b061542ee.png',5,2,1,0,'2026-01-18 14:06:21','2026-11-15 14:40:04'),(2,'进口猫粮 5kg','原装进口的日常主粮，主打无添加、原料可溯源。\n· 配料表前几位都是肉，动物蛋白为主，适口性稳定\n· 无人工色素与诱食剂，长期喂不容易养成重口味\n· 5kg 中等包装，单猫家庭一个月内吃完，新鲜度够\n适用：1 岁以上成猫｜规格：5kg/袋\n提示：换粮请按 7 天过渡，开封后密封避光保存。',199.00,80,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/67070844-b180-425b-a46c-f0262329ad5e.png',6,2,1,0,'2026-01-18 14:06:21','2026-11-15 12:55:30'),(3,'舒适狗窝','入门款软垫狗窝，靠「够软 + 能洗」解决日常刚需。\n· 加厚填充，趴下去有明显的包裹感，老犬关节更舒服\n· 外套可整体拆下机洗，掉毛季不用整窝换新\n· 底布防滑防潮，瓷砖地、阳台都能直接放\n适用：小型犬到中型犬｜规格：约 60×45cm\n提示：建议定期水洗或擦拭，阴干避免暴晒。',159.00,47,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/35146308-725b-4893-ad7a-a3effc2a7889.png',7,2,1,1,'2026-01-18 14:06:21','2026-11-14 15:46:12'),(4,'膨润土猫砂 10L','经典的膨润土结团砂，主打结团快、除臭稳。\n· 遇尿很快成团，铲的时候不散不粘铲，清理省事\n· 粉尘控制得不错，倒砂时不会满屋子白烟\n· 10L 装约够单猫用 3-4 周，日常囤货不心疼\n适用：全阶段猫咪｜规格：10L/袋\n提示：铺 5-7cm，每日铲除结团，两周整体换砂。',49.00,199,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/7f60ccad-55de-4fcf-be03-352cf97f315a.png',8,2,1,0,'2026-01-18 14:06:21','2026-11-14 15:46:12'),(6,'小型犬狗粮','给小体型犬做的小颗粒口粮，重点在「好嚼 + 护肠胃」。\n· 颗粒又小又薄，博美、泰迪这类小嘴也能一口一个\n· 添加益生元组合，换粮或吃多了不容易软便\n· 味道偏清淡，不容易养成挑食、天天讨零食的习惯\n适用：小型犬成犬｜规格：1.5kg/袋\n提示：换粮请按 7 天过渡，开封后密封避光保存。',35.90,100,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/4afd056e-e7bd-432c-a840-49f9ac553006.jpg',5,2,1,0,'2026-02-09 13:10:24','2026-11-14 15:46:12'),(7,'自制狗粮','家常风味的湿拌粮，适合拌着干粮一起喂。\n· 真肉真菜下锅，能看出食材本身，不是糊状肉泥\n· 水分足，不爱喝水的狗狗顺带补一点水\n· 单餐分量装，开封即食，拌粮、加餐都方便\n适用：3 月龄以上犬只｜规格：150g×5 袋\n提示：换粮请按 7 天过渡，开封后密封避光保存。',48.00,99,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/d76bb68d-2478-433b-aab2-8eab5bfd31d7.jpg',5,2,1,0,'2026-02-09 13:13:40','2026-11-14 15:46:12'),(8,'大中型犬成犬狗粮15kg','面向大狗的体能向主粮，免疫、关节、肠胃三项都照顾到。\n· 维生素 C/E 加活性益生菌，换季、运动后状态更稳\n· 添加葡萄糖胺，爱跳沙发、常上下楼的狗关节压力小\n· 粗蛋白≥26%，15kg 分成 2.5kg 小包，开一包吃一包更新鲜\n适用：1 岁以上中大型成犬｜规格：15kg/袋（2.5kg×6）\n提示：换粮请按 7 天过渡，开封后密封避光保存。',586.00,98,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/1daa8535-84a9-49db-a3b7-20a3aa76ddf9.jpg',5,2,1,0,'2026-02-09 13:22:37','2026-11-14 15:46:12'),(9,'进口冻干狗粮','冻干双拼粮，干粮里混冻干鸡肉，挑食狗的开口利器。\n· 冻干块占比够，混着吃香味足，不爱吃干粮的也能哄住\n· 低温冻干锁住营养，蛋白质结构破坏少\n· 4.5kg（10 磅）原装进口，小型犬能吃到两个月\n适用：小型犬全阶段｜规格：4.5kg/袋\n提示：换粮请按 7 天过渡，开封后密封避光保存。',233.00,100,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/4c1e1d97-fb67-43f5-bdba-79acaef3f319.jpg',5,2,1,0,'2026-02-09 13:52:11','2026-11-14 15:46:12'),(10,'德牧专用狗粮','给德牧这类大骨架犬配的高蛋白粮，幼犬到成犬都能吃。\n· 蛋白质给得足，生长期长肉、长骨架跟得上\n· 三拼设计（粮 + 冻干 + 肉松），适口性强不挑食\n· 随包附赠钙片，大狗成长期补钙不用另外买\n适用：德牧幼犬 / 成犬｜规格：2.5kg/袋\n提示：换粮请按 7 天过渡，开封后密封避光保存。',46.00,99,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/3ece7fae-fe6d-44de-b8ae-fc256f5d6d3b.jpg',5,2,1,0,'2026-02-09 14:30:30','2026-11-14 15:46:12'),(11,'博美专用狗粮2.5kg (5斤)','博美这类小体长毛犬的定制粮，盯着泪痕和毛发两件事。\n· 低敏蛋白源，辅助减少泪痕和眼周泛红\n· 颗粒小、脆度适中，博美的小牙咬得动不费劲\n· 添加卵磷脂类成分，长毛犬的毛量更蓬松\n适用：博美成犬 / 幼犬｜规格：2.5kg/袋（牛肉味）\n提示：换粮请按 7 天过渡，开封后密封避光保存。',51.00,100,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/ccceeb89-9585-4b8f-8731-19ed5c845763.jpg',5,2,1,0,'2026-02-09 14:35:54','2026-11-14 15:46:12'),(12,'博美专用狗粮','博美成犬的日常口粮，主打淡泪痕、护肠胃。\n· 以单一动物蛋白为主，敏感体质更容易适应\n· 小颗粒工艺，吃着不费牙，也不容易塞牙缝\n· 配方清淡少油，室内活动多的博美不容易长胖\n适用：博美成犬｜规格：2.5kg/袋\n提示：换粮请按 7 天过渡，开封后密封避光保存。',51.00,100,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/37fb257c-2bbc-447c-a898-79542cddbc4d.jpg',1,2,0,0,'2026-02-09 14:37:18','2026-11-14 15:46:12'),(13,'德牧专用狗粮','德牧的大包装口粮，40 斤装专门给饭量大的工作犬。\n· 20kg 一大袋，德牧这种饭量两个月不用补货\n· 鸡肉冻干 + 牛肉粒三拼，香味足，吃着不腻\n· 高蛋白高能量，训练量大也扛得住\n适用：德牧幼犬 / 成犬｜规格：20kg/袋\n提示：换粮请按 7 天过渡，开封后密封避光保存。',138.00,100,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/e7dcd436-9f9f-472d-bb40-f9965c1074cf.jpg',1,2,0,0,'2026-02-09 14:38:49','2026-11-14 15:46:12'),(14,'进口冻干狗粮','风干工艺的进口粮，羊肉加帝王鲑，主打低敏高适口。\n· 风干而非高温膨化，肉香保留更多，挑食狗也肯吃\n· 羊肉 + 帝王鲑双动物蛋白，皮肤敏感的犬更友好\n· 320g 小袋装，试口粮不心疼，带出门也方便\n适用：幼犬 / 成犬，中大型犬｜规格：320g/袋\n提示：换粮请按 7 天过渡，开封后密封避光保存。',134.28,100,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/e3098823-55fc-453e-874b-3fc3a28a05cb.jpg',1,2,0,0,'2026-02-09 14:40:18','2026-11-14 15:46:12'),(15,'大中型犬成犬狗粮15kg','同系列大狗粮的全价版，单喂这一种就能满足日常营养。\n· 全价配方，不用再额外补维生素、钙粉\n· 免疫向营养素组合，换季、疫苗期状态更稳定\n· 15kg 大袋，多犬家庭长期喂养更划算\n适用：1 岁以上中大型成犬｜规格：15kg/袋\n提示：换粮请按 7 天过渡，开封后密封避光保存。',586.00,100,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/1214af9c-c044-4a48-8e48-c412af96307d.jpg',1,2,0,0,'2026-02-09 14:42:05','2026-11-14 15:46:12'),(16,'自制狗粮','鲜食湿粮，真材实料下锅，适合当拌粮的「诱食剂」。\n· 肉类加蔬菜手工配比，看得见颗粒不是肉泥\n· 无防腐剂，当天做当天发，保质期短但干净\n· 不爱吃干粮的狗，拌两勺立刻开口\n适用：3 月龄以上犬只｜规格：150g×5 袋\n提示：换粮请按 7 天过渡，开封后密封避光保存。',46.00,100,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/276ee5b2-d90b-47e6-a93a-1cc79cc9532d.jpg',1,2,0,0,'2026-02-09 14:43:20','2026-11-14 15:46:12'),(17,'小型犬狗粮','小体型犬的日常口粮，小颗粒、低油、护肠胃。\n· 颗粒直径小，吉娃娃、约克夏这种迷你犬也能吃\n· 油脂控制得低，室内运动量小的狗不容易发胖\n· 添加膳食纤维，帮助成型，捡屎更体面\n适用：小型犬成犬｜规格：1.5kg/袋\n提示：换粮请按 7 天过渡，开封后密封避光保存。',35.90,100,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/5460f24a-6db1-4d50-8032-238ccf8ea8d0.jpg',1,2,0,0,'2026-02-09 14:44:13','2026-11-14 15:46:12'),(18,'边牧专用狗粮 中大型犬呵护骨骼钙磷配比全阶段10kg','边牧这类运动型犬的高能粮，骨骼和钙磷比例是重点。\n· 钙磷按比例配，跑跳多、处在长骨期的边牧更扛造\n· 蛋白与脂肪双高，训练、飞盘、奔跑后恢复更快\n· 10kg 中包装，中型犬一个月左右吃完\n适用：中大型犬全阶段｜规格：10kg/袋\n提示：换粮请按 7 天过渡，开封后密封避光保存。',159.00,100,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/1cff2dce-56d1-470f-ae15-2ffb1bcc6a3c.png',5,2,1,0,'2026-02-09 14:46:54','2026-11-14 15:46:12'),(19,'宠物磨牙棒','耐啃型磨牙棒，靠「咬」解决牙垢和无聊两件事。\n· 韧性足，中大型犬也要啃上一阵，不会三分钟吃完\n· 表面纹理能蹭掉牙面软垢，边啃边洁齿\n· 一根顶半天，主人上班时也能消耗它的精力\n适用：3 月龄以上犬只｜规格：约 12cm×10 根\n提示：玩耍时请在旁陪同，破损后立即停止使用。',72.00,99,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/880f880a-d70e-414d-9ea0-e9739de2ab79.png',1,2,1,0,'2026-02-09 14:50:00','2026-11-14 15:46:12'),(20,'皇家猫粮','皇家经典成猫粮，配方稳定，换粮期不容易翻车。\n· 大厂配方，营养指标稳定，多猫家庭好统一\n· 颗粒大小与硬度针对成猫设计，适口性口碑稳\n· 常备款，断粮应急、混粮过渡都好用\n适用：1 岁以上成猫｜规格：2kg/袋\n提示：换粮请按 7 天过渡，开封后密封避光保存。',190.00,100,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/8239491b-1342-40a3-9705-d50d85b16c59.png',6,2,1,0,'2026-02-09 14:51:37','2026-11-14 15:46:12'),(21,'鸭肉干狗狗零食','纯鸭肉烘干零食，主打低敏、清爽不上火。\n· 鸭肉属凉性蛋白，容易泪痕、皮肤痒的狗更友好\n· 整片低温烘干，撕开有肉丝，不是压制肉饼\n· 训练奖励、剪完指甲后的安抚都很顺手\n适用：3 月龄以上犬只｜规格：500g/袋\n提示：零食不超过每日热量 10%，开封后尽快食用。',65.00,100,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/0fcd5c1a-47ce-43a1-a3db-b17856e4952f.png',1,2,1,0,'2026-02-09 14:53:03','2026-11-14 15:46:12'),(22,'宠物零食罐头','小罐装零食罐，一餐一罐不浪费，拌粮提味。\n· 肉块可见、汤汁足，拌干粮能明显加快进食速度\n· 单罐分量小，单猫单犬一次吃完，不剩不坏\n· 质地软，牙口不好的老犬老猫也能吃\n适用：全阶段猫犬｜规格：85g/罐\n提示：零食不超过每日热量 10%，开封后尽快食用。',22.90,100,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/6dd7a445-916e-4a8a-b615-5f7406125750.png',1,2,1,0,'2026-02-09 14:54:09','2026-11-14 15:46:12'),(23,'宠物零食猫零食猫条','猫条类互动零食，喂药、剪指甲时的注意力转移器。\n· 质地细腻，猫容易舔食，裹着药片一起喂也吃得下去\n· 独立小包装，一次一条，开封不返潮\n· 口味多，挑食猫也能找到愿意吃的那款\n适用：3 月龄以上猫咪｜规格：14g×30 条\n提示：零食不超过每日热量 10%，开封后尽快食用。',62.00,100,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/fe2bab3a-3bfd-49f0-8efb-e7d1db7cc5b8.png',1,2,1,0,'2026-02-09 14:55:15','2026-11-14 15:46:12'),(24,'泰国进口 猫罐头85g*24罐 (汤汁型)','汤汁型进口主食罐，补水和适口性一起解决。\n· 汤汁多，不爱喝水的猫靠罐头补一部分水分\n· 24 罐整箱，日常喂食、拌粮都够用一阵\n· 肉块完整不是肉泥，猫舔之前还能嚼两下\n适用：全阶段猫咪｜规格：85g×24 罐\n提示：零食不超过每日热量 10%，开封后尽快食用。',95.00,99,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/7b37934d-491d-40c1-a9d0-c30bb59a6e8f.png',1,2,1,1,'2026-02-09 14:56:34','2026-11-14 15:46:12'),(25,'宠物狗狗零食鸡肉干鸭肉干','鸡鸭双拼肉干组合，一次买到两种口味。\n· 纯肉切片烘干，没有淀粉填充，用手能撕开\n· 鸡肉清淡、鸭肉低敏，可以按身体状态换着喂\n· 混合装便宜，适合先试出它更爱哪一种\n适用：3 月龄以上犬只｜规格：500g 混合装\n提示：零食不超过每日热量 10%，开封后尽快食用。',70.60,100,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/ee8e2c56-22eb-4c23-a423-b7052060519c.png',1,2,1,0,'2026-02-09 14:58:10','2026-11-14 15:46:12'),(26,'猫罐头24罐整箱85g罐12罐营养猫咪主食','整箱主食罐，日常囤货款，主打「便宜但真肉」。\n· 24 罐整箱，单罐成本低，天天喂也不心疼\n· 肉泥细腻，幼猫、老年猫都能轻松舔食\n· 口味轮换着喂，避免长期单一饮食导致挑食\n适用：3 月龄以上猫咪｜规格：85g×24 罐\n提示：零食不超过每日热量 10%，开封后尽快食用。',34.80,99,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/cfc1d6ed-c0db-46da-8198-b30ee1158fac.png',1,2,1,1,'2026-02-09 15:00:06','2026-11-14 15:46:12'),(27,'狗窝保暖冬季封闭式狗狗四季通用睡垫','冬季半封闭狗窝，靠「围起来」把体温锁住。\n· 半包围结构，狗钻进去有安全感，冬天睡得更沉\n· 内里加绒，直接接触皮肤也暖，不用另垫毛毯\n· 外套可拆洗，一个冬天不用整窝淘汰\n适用：中小型犬｜规格：约 50×40cm\n提示：建议定期水洗或擦拭，阴干避免暴晒。',35.00,100,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/01d035f7-03d9-4a25-9138-187397189bd1.png',7,2,1,0,'2026-02-09 15:02:38','2026-11-14 15:46:12'),(28,'狗窝冬季保暖可拆洗小型犬狗床','小型犬的冬季睡床，加厚垫层加全可拆洗。\n· 垫层厚实，老犬起身不硌关节\n· 外套拉链全拆，机洗不跑形\n· 边缘加高，小型犬喜欢蜷着睡，有包围感\n适用：小型犬｜规格：约 55×45cm\n提示：建议定期水洗或擦拭，阴干避免暴晒。',125.00,100,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/a27fd4e1-8212-4198-8d69-03262d0e3b4e.png',7,2,1,0,'2026-02-09 15:05:14','2026-11-14 15:46:12'),(29,'猫抓柱仙人掌立式猫抓','立式猫抓柱，长得像仙人掌，能抓也能当摆件。\n· 剑麻绳包裹，耐抓不易掉屑，比瓦楞纸耐用得多\n· 立式高度够猫伸展身体，抓完顺便拉个伸\n· 造型可爱，放客厅不违和，不用藏在角落\n适用：全阶段猫咪｜规格：高约 50cm\n提示：玩耍时请在旁陪同，破损后立即停止使用。',40.00,98,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/c7ad3d6a-c00d-476f-871b-ce8cd1821cc5.png',2,2,1,3,'2026-02-09 15:06:52','2026-11-14 15:46:12'),(30,'小型犬猫咪碗','小容量食碗，给小型犬和猫用的日常餐具。\n· 碗口浅、碗身低，短鼻猫犬低头不费劲\n· 自重大，猫推不动，不容易打翻洒一地\n· 可进洗碗机，每天换水洗一次也方便\n适用：小型犬 / 猫咪｜规格：约 300ml\n提示：请按说明使用，出现不适请停止使用。',16.00,96,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/d6f721fc-6890-465a-acf3-de75b7e1152c.png',2,2,1,2,'2026-02-09 15:08:00','2026-11-14 15:46:12'),(31,'宠物饮水机','循环活水饮水机，专治「不爱喝水」的猫狗。\n· 流动水更吸引猫主动喝，对泌尿问题多的猫有实际帮助\n· 多层过滤拦得住毛发和杂质，水放两天也不发黏\n· 大容量水箱，出差两天不用惦记着加水\n适用：猫咪 / 中小型犬｜规格：2L 水箱\n提示：请按说明使用，出现不适请停止使用。',264.00,100,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/b40970b1-6386-42f4-aee8-e9b9ebc9fca3.png',2,2,1,0,'2026-02-09 15:08:51','2026-11-14 15:46:12'),(32,'猫狗泪痕口服液','针对泪痕的日常调理液，猫狗都能用。\n· 从饮食端调节，辅助减少眼周分泌物堆积\n· 滴管设计，直接喂或拌粮都行，不用硬灌\n· 配方温和，可长期小剂量使用\n适用：有泪痕困扰的猫犬｜规格：30ml/瓶\n提示：属护理或保健用品，不能替代兽医诊疗，症状持续请就医。',56.00,98,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/9842cfc8-e17b-4b91-8bf3-4af94f7410f1.png',4,2,1,1,'2026-02-09 15:09:59','2026-11-14 15:46:12'),(33,'狗狗玩具耐咬磨牙球','耐咬弹力球，磨牙和扔接两用。\n· 天然橡胶弹性好，落地会弹，狗自己也能追着玩\n· 表面凸起按摩牙龈，换牙期啃着更舒服\n· 尺寸适中不易误吞，室内外都能用\n适用：中小型犬｜规格：直径约 7cm\n提示：玩耍时请在旁陪同，破损后立即停止使用。',17.80,99,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/49a4ec96-e5ed-4a99-9a53-8b43f6cc26e0.png',3,2,1,0,'2026-02-09 15:11:59','2026-11-14 15:46:12'),(34,'宠物洁牙清洁指套','指套式洁牙工具，比牙刷更容易被接受。\n· 套在手指上操作，力度可控，猫狗抗拒度低\n· 表面磨砂纹理，擦掉牙菌斑比棉签有效\n· 一次性使用，用完即弃，不用消毒晾干\n适用：猫犬通用｜规格：50 只/盒\n提示：请按说明使用，出现不适请停止使用。',18.80,100,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/bef0d314-be04-4105-b9ea-e334172b6d2b.png',2,2,1,0,'2026-02-09 15:13:24','2026-11-14 15:46:12'),(35,'猫咪洗耳液','猫咪日常耳道清洁液，配合棉片使用。\n· 温和不刺激，滴入后猫甩头就能把脏东西带出来\n· 帮助软化耳垢，减少耳道异味\n· 定期用能降低耳螨复发的概率\n适用：猫咪（犬可用）｜规格：60ml/瓶\n提示：属护理或保健用品，不能替代兽医诊疗，症状持续请就医。',29.90,99,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/71d049c4-ff1a-463e-ab7a-1669b1ee3007.png',2,2,1,0,'2026-02-09 15:14:25','2026-11-14 15:46:12'),(36,'幼猫全价幼猫粮鲜肉冻干奶猫干湿两吃2kg','离乳到 12 月龄幼猫的主粮，鲜肉加冻干，干湿两吃。\n· 颗粒小、易泡软，刚断奶的牙口也能吃\n· 高蛋白高热量，生长期长肉、长毛跟得上\n· 可干喂也可加水泡成湿粮，一袋两种用法\n适用：2-12 月龄幼猫｜规格：2kg/袋\n提示：换粮请按 7 天过渡，开封后密封避光保存。',104.00,100,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/38c7902e-b8bd-4253-8369-c41a0b719d52.png',2,2,1,0,'2026-02-09 15:18:16','2026-11-14 15:46:12'),(37,'皇家猫粮 美短成猫粮 ASA31 通用粮 12月以上 2KG','美短专用配方，针对易胖、易起毛球的中大体型猫。\n· 蛋白比例偏高，帮助维持美短的肌肉量\n· 添加化毛成分，毛量大的猫减少毛球呕吐\n· 颗粒偏大，逼着它多嚼两下，吃得更慢更稳\n适用：1 岁以上美短 / 中大体型猫｜规格：2kg/袋\n提示：换粮请按 7 天过渡，开封后密封避光保存。',164.00,97,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/abcbe73c-d119-433c-bc41-b4f8d398f30e.png',6,2,1,0,'2026-02-09 15:19:24','2026-11-14 15:46:12'),(38,'鲜肉双拼猫粮','鲜肉加冻干双拼，主打高适口、低诱食剂。\n· 鲜肉含量高，开袋是肉香不是香精味\n· 冻干块单独混装，挑食猫也愿意先吃冻干再吃粮\n· 无谷配方，肠胃弱的猫适应期更短\n适用：1 岁以上成猫｜规格：1.5kg/袋\n提示：换粮请按 7 天过渡，开封后密封避光保存。',49.90,99,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/f9276034-fa3c-4d3f-8f3b-6f0c91573866.png',6,2,1,0,'2026-02-09 15:21:13','2026-11-14 15:46:12'),(39,'全能优选成猫粮肠道舒适型调理粮2Kg猫咪主食粮','肠道敏感猫的调理粮，主打「吃了不软便」。\n· 益生菌加益生元组合，换粮、应激期更稳\n· 单一主蛋白源，减少过敏概率\n· 颗粒酥脆不硬，老猫也咬得动\n适用：1 岁以上成猫（肠道敏感）｜规格：2kg/袋\n提示：换粮请按 7 天过渡，开封后密封避光保存。',145.50,96,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/b4cb33e0-92db-493f-91d3-3adc8242a1f5.png',6,2,1,1,'2026-02-09 15:22:48','2026-11-14 15:46:12'),(44,'冻干鸡肉粒 500g','纯冻干鸡肉粒，训练奖励和拌粮都用得上。\n· 整块鸡胸低温冻干，撕开是肉纤维，不是压制的肉粒\n· 高蛋白低脂，控体重的狗也能当奖励\n· 干吃、泡水、拌粮都合适，猫狗通用\n适用：3 月龄以上猫犬｜规格：500g/罐\n提示：零食不超过每日热量 10%，开封后尽快食用。',58.00,200,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/0fcd5c1a-47ce-43a1-a3db-b17856e4952f.png',1,2,1,0,'2026-10-14 20:55:56','2026-11-14 15:46:12'),(45,'宠物羊奶粉 400g','幼猫幼犬用的羊奶粉，断奶期和体弱期都能补。\n· 羊奶脂肪球更小，比牛奶好消化，不容易拉稀\n· 可冲成奶水直接喝，也能拌进奶糕里\n· 母犬母猫奶水不足时的补充方案\n适用：幼猫幼犬 / 孕哺期母犬母猫｜规格：400g/罐\n提示：零食不超过每日热量 10%，开封后尽快食用。',45.00,150,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/880f880a-d70e-414d-9ea0-e9739de2ab79.png',1,6,1,0,'2026-10-14 20:55:56','2026-11-14 15:46:12'),(46,'狗狗鸡肉罐头 375g*12罐','整箱鸡肉罐头，拌粮开胃的主力。\n· 375g 大罐，中大型犬一餐刚好，不用开两罐\n· 整箱 12 罐，主粮之外长期拌着喂更省事\n· 汤汁足，干粮拌进去能提高整餐的进食量\n适用：3 月龄以上犬只｜规格：375g×12 罐\n提示：零食不超过每日热量 10%，开封后尽快食用。',89.00,120,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/6dd7a445-916e-4a8a-b615-5f7406125750.png',1,8,1,0,'2026-10-14 20:55:56','2026-11-14 15:46:12'),(47,'幼猫奶糕 1.5kg','离乳期幼猫的奶糕，介于奶粉和干粮之间的过渡食物。\n· 质地软、易泡开，断奶后牙龈敏感也能吃\n· 热量密度高，一餐量少也能吃饱\n· 拌温水调成糊状，比直接换干粮更平缓\n适用：1-4 月龄幼猫｜规格：1.5kg/袋\n提示：换粮请按 7 天过渡，开封后密封避光保存。',69.00,100,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/fe2bab3a-3bfd-49f0-8efb-e7d1db7cc5b8.png',1,14,1,0,'2026-10-14 20:55:56','2026-11-14 15:46:12'),(48,'宠物益生菌冻干','冻干形态的益生菌，拌粮里不容易被高温破坏。\n· 活菌冻干保活，开袋后不马上失活\n· 针对软便、换粮应激、吃坏肚子后的菌群恢复\n· 无味粉末，拌进罐头、湿粮里吃不出来\n适用：猫犬通用｜规格：2g×30 支\n提示：属护理或保健用品，不能替代兽医诊疗，症状持续请就医。',39.90,180,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/ee8e2c56-22eb-4c23-a423-b7052060519c.png',1,2,1,0,'2026-10-14 20:55:56','2026-11-14 15:46:12'),(49,'猫咪冻干零食 多口味','纯肉冻干零食，多口味轮换不腻。\n· 单一肉源冻干，成分表干净，过敏源好排查\n· 口感酥，猫咪磨牙、解馋都合适\n· 多口味组合装，挑食的猫也能试出偏好\n适用：3 月龄以上猫咪｜规格：100g×3 罐\n提示：零食不超过每日热量 10%，开封后尽快食用。',55.00,160,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/0fcd5c1a-47ce-43a1-a3db-b17856e4952f.png',1,6,1,0,'2026-10-14 20:55:56','2026-11-14 15:46:12'),(50,'宠物自动喂食器','自动喂食器，解决出差、加班时的定时定量。\n· 可设定每天多餐与每餐克数，控制体重有效\n· 大容量粮仓，短途出差三四天不用求人喂猫\n· 断电有备用电池，不会因为跳闸饿一天\n适用：猫咪 / 中小型犬｜规格：4L 粮仓\n提示：请按说明使用，出现不适请停止使用。',199.00,60,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/b40970b1-6386-42f4-aee8-e9b9ebc9fca3.png',2,8,1,0,'2026-10-14 20:55:56','2026-11-14 15:46:12'),(51,'宠物牵引绳 反光款','反光款牵引绳，夜遛更安全。\n· 整条绳身织入反光丝，车灯一照整条发亮\n· 加厚尼龙，中大型犬猛冲也不容易磨断\n· 手柄有软垫，长时间牵着不勒手\n适用：小型犬到大型犬｜规格：1.5m / 2m 可选\n提示：请按说明使用，出现不适请停止使用。',29.00,200,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/d6f721fc-6890-465a-acf3-de75b7e1152c.png',2,14,1,0,'2026-10-14 20:55:56','2026-11-14 15:46:12'),(52,'宠物指甲剪 带挫刀','带挫刀的指甲剪，剪完顺手磨圆，防抓伤也防劈裂。\n· 刀口带安全挡片，不容易一次剪太深伤到血线\n· 尾部挫刀，剪完打磨一下，边缘不刮手\n· 小尺寸刀头，猫和小型犬的细指甲也剪得准\n适用：猫犬通用｜规格：含挫刀 1 把\n提示：请按说明使用，出现不适请停止使用。',19.90,150,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/bef0d314-be04-4105-b9ea-e334172b6d2b.png',2,2,1,0,'2026-10-14 20:55:56','2026-11-14 15:46:12'),(53,'宠物排梳 去浮毛','去浮毛排梳，换毛季的刚需工具。\n· 钢针根部有软垫，贴皮肤梳也不戳\n· 针距适中，能带出底绒又不至于扯疼\n· 一梳到底，长毛猫狗打结也能慢慢梳开\n适用：长毛 / 中长毛猫犬｜规格：中号\n提示：请按说明使用，出现不适请停止使用。',16.00,220,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/71d049c4-ff1a-463e-ab7a-1669b1ee3007.png',2,6,1,0,'2026-10-14 20:55:56','2026-11-14 15:46:12'),(54,'宠物尿垫 50片装','加厚尿垫，幼犬训练和老年犬失禁都用得上。\n· 五层结构，吸水后表面回干，爪子不会踩得到处是\n· 底层防漏膜，地板不留印\n· 50 片装，日常消耗不心疼\n适用：幼犬 / 老年犬 / 术后犬｜规格：60×60cm×50 片\n提示：建议定期水洗或擦拭，阴干避免暴晒。',39.00,300,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/71d049c4-ff1a-463e-ab7a-1669b1ee3007.png',2,8,1,0,'2026-10-14 20:55:56','2026-11-14 15:46:12'),(55,'宠物航空箱 大号','大号航空箱，托运和自驾都能用。\n· 顶部与侧面双向开门，放狗进去不用硬塞\n· 四周通风孔多，夏天不至于闷\n· 结构结实，符合常见托运尺寸要求\n适用：中型犬（约 15kg 内）｜规格：约 68×48×51cm\n提示：请按说明使用，出现不适请停止使用。',129.00,80,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/b40970b1-6386-42f4-aee8-e9b9ebc9fca3.png',2,14,1,0,'2026-10-14 20:55:56','2026-11-14 15:46:12'),(56,'宠物胸背带 防挣脱','防挣脱胸背带，专治「一转身就脱逃」的狗。\n· 三点受力，拉力分散到胸口而不是脖子\n· 卡扣带双重保险，猛冲也不容易崩开\n· 反光条加透气网布，夜遛与夏天都合适\n适用：小型犬到大型犬｜规格：S/M/L 可选\n提示：请按说明使用，出现不适请停止使用。',35.00,140,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/d6f721fc-6890-465a-acf3-de75b7e1152c.png',2,2,1,0,'2026-10-14 20:55:56','2026-11-14 15:46:12'),(57,'猫咪逗猫棒 替换头','逗猫棒替换头，旧杆子不用整根换。\n· 羽毛加铃铛，晃动时有声有形，猫的注意力一下就过来\n· 弹力绳连接，甩起来轨迹不僵硬\n· 卡扣式安装，几秒换头，多备几个换着玩\n适用：全阶段猫咪｜规格：3 个/组\n提示：玩耍时请在旁陪同，破损后立即停止使用。',12.00,250,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/49a4ec96-e5ed-4a99-9a53-8b43f6cc26e0.png',3,6,1,0,'2026-10-14 20:55:56','2026-11-14 15:46:12'),(58,'狗狗飞盘 耐咬','软胶飞盘，扔接游戏用，也能当磨牙玩具。\n· 软胶材质，接盘时不会磕到牙龈\n· 飞行轨迹稳，新手也能扔直线\n· 耐咬不易碎，被咬出缺口也不会掉硬渣\n适用：中型犬到大型犬｜规格：直径约 20cm\n提示：玩耍时请在旁陪同，破损后立即停止使用。',25.00,130,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/49a4ec96-e5ed-4a99-9a53-8b43f6cc26e0.png',3,8,1,0,'2026-10-14 20:55:56','2026-11-14 15:46:12'),(59,'宠物发声玩具 小鸡','发声小鸡玩具，挤压会叫，解闷神器。\n· 一压一叫，狗的捕猎欲被勾起来，自己就能玩很久\n· 毛绒外层软，抱着啃不伤口腔\n· 轻巧好叼，小型犬也能轻松甩动\n适用：小型犬 / 猫咪｜规格：约 15cm\n提示：玩耍时请在旁陪同，破损后立即停止使用。',18.00,170,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/49a4ec96-e5ed-4a99-9a53-8b43f6cc26e0.png',3,14,1,0,'2026-10-14 20:55:56','2026-11-14 15:46:12'),(60,'猫咪隧道 折叠款','折叠款猫咪隧道，钻洞躲藏的快乐源泉。\n· 内壁有响纸，猫一钻进去就沙沙响，越玩越兴奋\n· 可折成扁平，收起来塞沙发底或柜缝\n· 两端开口，多猫家庭能玩「堵截」\n适用：全阶段猫咪｜规格：长约 120cm\n提示：玩耍时请在旁陪同，破损后立即停止使用。',42.00,90,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/c7ad3d6a-c00d-476f-871b-ce8cd1821cc5.png',3,2,1,0,'2026-10-14 20:55:56','2026-11-14 15:46:12'),(61,'狗狗毛绒玩具 结绳','结绳毛绒玩具，磨牙洁齿和拔河两用。\n· 棉绳穿过毛绒本体，扯不断也咬不散\n· 绳结摩擦牙面，边玩边带走软垢\n· 主人拿一头、狗咬一头，互动性强\n适用：中小型犬｜规格：长约 30cm\n提示：玩耍时请在旁陪同，破损后立即停止使用。',22.00,160,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/49a4ec96-e5ed-4a99-9a53-8b43f6cc26e0.png',3,6,1,0,'2026-10-14 20:55:56','2026-11-14 15:46:12'),(62,'猫咪激光笔 逗猫','充电式激光笔，解放双手的自动逗猫模式。\n· 自动模式随机变换光点轨迹，猫自己就能玩半天\n· 充电锂电池，不用一直买纽扣电池\n· 光点亮度可控，不会刺到猫眼\n适用：全阶段猫咪｜规格：USB 充电\n提示：玩耍时请在旁陪同，破损后立即停止使用。',28.00,110,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/c7ad3d6a-c00d-476f-871b-ce8cd1821cc5.png',3,8,1,0,'2026-10-14 20:55:56','2026-11-14 15:46:12'),(63,'宠物漏食球','漏食球，藏食益智、防暴食。\n· 转动才会掉粮，吃一顿饭要动半天脑子\n· 可调出粮口大小，按体型和食量控制难度\n· 吃饭快的狗用它，能明显拉长进食时间\n适用：猫犬通用｜规格：直径约 8cm\n提示：玩耍时请在旁陪同，破损后立即停止使用。',26.00,120,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/49a4ec96-e5ed-4a99-9a53-8b43f6cc26e0.png',3,14,1,0,'2026-10-14 20:55:56','2026-11-14 15:46:12'),(64,'体外驱虫滴剂 犬用','犬用体外驱虫滴剂，滴在颈背即可。\n· 针对跳蚤、蜱虫，滴后药物在皮脂层扩散\n· 滴管定量，按体重选规格，不用自己算\n· 一次给药维持约一个月，按月滴即可\n适用：8 周龄以上犬只｜规格：按体重分规格\n提示：属护理或保健用品，不能替代兽医诊疗，症状持续请就医。',68.00,140,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/9842cfc8-e17b-4b91-8bf3-4af94f7410f1.png',4,2,1,0,'2026-10-14 20:55:56','2026-11-14 15:46:12'),(65,'体内驱虫药 猫用','猫用体内驱虫药，针对蛔虫、绦虫。\n· 按体重给药，剂量清楚，不用掰片估量\n· 适口性做过处理，拌罐头里比较好喂\n· 常规预防建议每 3 个月一次\n适用：6 周龄以上猫咪｜规格：按体重分规格\n提示：属护理或保健用品，不能替代兽医诊疗，症状持续请就医。',55.00,130,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/9842cfc8-e17b-4b91-8bf3-4af94f7410f1.png',4,6,1,0,'2026-10-14 20:55:56','2026-11-14 15:46:12'),(66,'宠物益生菌 肠胃调理','肠胃调理益生菌，拉稀、软便、应激期用。\n· 多菌株复合，比单一菌株更适合紊乱后的菌群重建\n· 独立小袋，一次一包，剂量不会过量\n· 粉剂可拌粮拌水，喂起来不费劲\n适用：猫犬通用｜规格：2g×30 袋\n提示：属护理或保健用品，不能替代兽医诊疗，症状持续请就医。',48.00,190,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/9842cfc8-e17b-4b91-8bf3-4af94f7410f1.png',4,8,1,0,'2026-10-14 20:55:56','2026-11-14 15:46:12'),(67,'宠物复合维生素','复合维生素片，日常营养的兜底补充。\n· 覆盖维生素与微量元素，长期自制粮的家庭更需要\n· 片剂可掰，小型犬猫按半片给\n· 有肉味涂层，直接当零食喂也能吃下去\n适用：3 月龄以上猫犬｜规格：200 片/瓶\n提示：零食不超过每日热量 10%，开封后尽快食用。',62.00,100,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/9842cfc8-e17b-4b91-8bf3-4af94f7410f1.png',4,14,1,0,'2026-10-14 20:55:56','2026-11-14 15:46:12'),(68,'宠物伤口消毒喷雾','宠物专用外伤消毒喷雾，小伤口先用它。\n· 喷头设计，不用手碰伤口，猫狗挣扎时也好操作\n· 温和不刺痛，适合擦伤、趾间炎表面消毒\n· 也可用于术前术后局部清洁\n适用：猫犬通用｜规格：100ml/瓶\n提示：属护理或保健用品，不能替代兽医诊疗，症状持续请就医。',33.00,150,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/9842cfc8-e17b-4b91-8bf3-4af94f7410f1.png',4,2,1,0,'2026-10-14 20:55:56','2026-11-14 15:46:12'),(69,'宠物滴眼液 清洁','清洁型滴眼液，日常擦洗眼周用。\n· 温和无刺激，冲掉眼屎和灰尘，减少泪痕堆积\n· 单支独立包装，一次一支不污染\n· 也可用于洗澡后冲洗眼周残留\n适用：猫犬通用｜规格：10ml×10 支\n提示：属护理或保健用品，不能替代兽医诊疗，症状持续请就医。',36.00,120,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/9842cfc8-e17b-4b91-8bf3-4af94f7410f1.png',4,6,1,0,'2026-10-14 20:55:56','2026-11-14 15:46:12'),(70,'金毛专用狗粮 成犬','金毛成犬粮，毛发和骨骼是重点。\n· 高蛋白配比，维持金毛的肌肉量和体重\n· 添加鱼油类成分，毛色更亮、掉毛期更整齐\n· 颗粒偏大，金毛这种大嘴吃起来不费劲\n适用：1 岁以上金毛 / 大型犬｜规格：10kg/袋\n提示：换粮请按 7 天过渡，开封后密封避光保存。',268.00,85,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/b631cece-76b2-4d1b-ae9f-d24b061542ee.png',5,8,1,0,'2026-10-14 20:55:56','2026-11-14 15:46:12'),(71,'泰迪专用狗粮 小型犬','泰迪专用粮，低敏配方盯泪痕。\n· 单一动物蛋白为主，减少过敏引起的眼周泛红\n· 小颗粒，泰迪的小嘴一口一个，不塞牙\n· 添加卵磷脂，卷毛犬的毛量更蓬松\n适用：泰迪 / 小型犬｜规格：2.5kg/袋\n提示：换粮请按 7 天过渡，开封后密封避光保存。',158.00,95,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/4afd056e-e7bd-432c-a840-49f9ac553006.jpg',5,14,1,0,'2026-10-14 20:55:56','2026-11-14 15:46:12'),(72,'老年犬狗粮 低脂','老年犬低脂粮，关节和消化一起顾。\n· 脂肪含量降低，活动量少的老狗不容易发胖\n· 添加关节养护成分，上下楼更轻松\n· 颗粒做了软化处理，牙口不好的老犬也咬得动\n适用：7 岁以上中老年犬｜规格：5kg/袋\n提示：换粮请按 7 天过渡，开封后密封避光保存。',189.00,70,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/1daa8535-84a9-49db-a3b7-20a3aa76ddf9.jpg',5,2,1,0,'2026-10-14 20:55:56','2026-11-14 15:46:12'),(73,'全价幼犬狗粮 5kg','全价幼犬粮，成长配方钙磷均衡。\n· 钙磷按比例配，长骨期不容易出现发育问题\n· 高蛋白高热量，幼犬一天一个样也供得上\n· 颗粒小且易泡软，2 月龄断奶期就能吃\n适用：2-12 月龄幼犬｜规格：5kg/袋\n提示：换粮请按 7 天过渡，开封后密封避光保存。',139.00,110,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/d76bb68d-2478-433b-aab2-8eab5bfd31d7.jpg',5,6,1,0,'2026-10-14 20:55:56','2026-11-14 15:46:12'),(74,'布偶猫专用猫粮','布偶专用粮，长毛猫的化毛与毛量管理。\n· 添加化毛成分，减少毛球堆积和干呕\n· 高蛋白配比，维持布偶的大体型和肌肉\n· 颗粒偏大，逼着它多嚼，吃得更慢\n适用：1 岁以上布偶 / 长毛猫｜规格：2kg/袋\n提示：换粮请按 7 天过渡，开封后密封避光保存。',219.00,75,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/8239491b-1342-40a3-9705-d50d85b16c59.png',6,8,1,0,'2026-10-14 20:55:56','2026-11-14 15:46:12'),(75,'成猫冻干猫粮 双拼','成猫冻干双拼粮，高肉含量，挑食猫的开口款。\n· 干粮加冻干块，香味比普通膨化粮更足\n· 动物蛋白占比高，长期吃毛色和体型更稳\n· 无谷配方，肠胃弱的猫适应更快\n适用：1 岁以上成猫｜规格：1.8kg/袋\n提示：换粮请按 7 天过渡，开封后密封避光保存。',178.00,88,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/f9276034-fa3c-4d3f-8f3b-6f0c91573866.png',6,14,1,0,'2026-10-14 20:55:56','2026-11-14 15:46:12'),(76,'无谷猫粮 全阶段','无谷全阶段猫粮，低敏肠胃友好。\n· 不含玉米小麦，减少谷物过敏引起的软便\n· 全阶段配方，幼猫到成猫不用换粮\n· 蛋白来源集中，配料表短，过敏源好排查\n适用：全阶段猫咪｜规格：2kg/袋\n提示：换粮请按 7 天过渡，开封后密封避光保存。',165.00,92,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/b4cb33e0-92db-493f-91d3-3adc8242a1f5.png',6,2,1,0,'2026-10-14 20:55:56','2026-11-14 15:46:12'),(77,'幼猫全价猫粮 2kg','幼猫全价粮，奶猫成长的第一口干粮。\n· 高热量高蛋白，支撑生长期快速发育\n· 颗粒小，2 月龄幼猫也能轻松咬动\n· 可泡软喂，从奶到粮过渡更平缓\n适用：2-12 月龄幼猫｜规格：2kg/袋\n提示：换粮请按 7 天过渡，开封后密封避光保存。',128.00,105,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/67070844-b180-425b-a46c-f0262329ad5e.png',6,6,1,0,'2026-10-14 20:55:56','2026-11-14 15:46:12'),(78,'大型犬狗窝 加厚','大型犬加厚狗窝，四季通用可拆洗。\n· 加厚填充，大狗压下去也不会贴地\n· 外套全拆洗，掉毛季一周洗一次不费劲\n· 加大尺寸，金毛、萨摩这类能整只摊开睡\n适用：大型犬｜规格：约 90×70cm\n提示：建议定期水洗或擦拭，阴干避免暴晒。',168.00,55,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/01d035f7-03d9-4a25-9138-187397189bd1.png',7,8,1,0,'2026-10-14 20:55:56','2026-11-14 15:46:12'),(79,'宠物帐篷窝 便携','便携帐篷窝，出门露营、回老家都能带走。\n· 折叠后像个提包，塞后备箱不占地\n· 半封闭结构，陌生环境里狗更有安全感\n· 底布防水，草地、沙滩都能直接铺\n适用：中小型犬 / 猫咪｜规格：约 60×45cm\n提示：建议定期水洗或擦拭，阴干避免暴晒。',98.00,65,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/a27fd4e1-8212-4198-8d69-03262d0e3b4e.png',7,14,1,0,'2026-10-14 20:55:56','2026-11-14 15:46:12'),(80,'四季通用狗垫','四季通用狗垫，哪里需要铺哪里。\n· 一面绒一面牛津布，冬天翻过来用\n· 底层防滑防水，瓷砖上不乱跑也不透湿\n· 可机洗，脏了直接丢洗衣机\n适用：猫犬通用｜规格：约 70×50cm\n提示：建议定期水洗或擦拭，阴干避免暴晒。',58.00,140,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/35146308-725b-4893-ad7a-a3effc2a7889.png',7,2,1,0,'2026-10-14 20:55:56','2026-11-14 15:46:12'),(81,'泰迪犬狗窝 小型','泰迪小型犬狗窝，保暖封闭式深睡款。\n· 深窝结构，泰迪喜欢钻进去蜷成一团\n· 内里加绒，冬天不用另垫毯子\n· 尺寸收得紧，小型犬躺在里面更有包裹感\n适用：泰迪 / 小型犬｜规格：约 45×40cm\n提示：建议定期水洗或擦拭，阴干避免暴晒。',78.00,90,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/01d035f7-03d9-4a25-9138-187397189bd1.png',7,6,1,0,'2026-10-14 20:55:56','2026-11-14 15:46:12'),(82,'豆腐猫砂 6L','豆腐猫砂，结团快、可冲厕所。\n· 植物纤维原料，误食一点也无大碍\n· 结团紧实，铲屎不粘铲，可少量分批冲马桶\n· 粉尘极低，家里地板和猫爪都干净\n适用：全阶段猫咪｜规格：6L/袋\n提示：铺 5-7cm，每日铲除结团，两周整体换砂。',45.00,240,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/7f60ccad-55de-4fcf-be03-352cf97f315a.png',8,8,1,0,'2026-10-14 20:55:56','2026-11-14 15:46:12'),(83,'混合猫砂 除臭','豆腐膨润土混合砂，除臭和结团折中方案。\n· 膨润土负责结团，豆腐砂负责吸味和低尘\n· 除臭效果比纯豆腐砂更持久\n· 脚感接近天然砂，换砂时猫不容易拒用\n适用：全阶段猫咪｜规格：6L/袋\n提示：铺 5-7cm，每日铲除结团，两周整体换砂。',52.00,200,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/7f60ccad-55de-4fcf-be03-352cf97f315a.png',8,14,1,0,'2026-10-14 20:55:56','2026-11-14 15:46:12'),(84,'松木猫砂 10L','天然松木猫砂，清香除味，可冲厕。\n· 松木遇尿化成木屑，铲起来是干爽的一大块\n· 自带木质清香，掩盖异味不靠香精\n· 重量轻，一袋拎起来不费劲\n适用：全阶段猫咪｜规格：10L/袋\n提示：铺 5-7cm，每日铲除结团，两周整体换砂。',39.00,160,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/7f60ccad-55de-4fcf-be03-352cf97f315a.png',8,2,1,0,'2026-10-14 20:55:56','2026-11-14 15:46:12'),(85,'水晶猫砂 吸水','水晶猫砂，强吸水、低粉尘。\n· 硅胶颗粒吸尿后变色，看到变色就知道该铲了\n· 几乎不产生粉尘，呼吸道敏感的猫更友好\n· 一袋用得更久，长期成本低\n适用：全阶段猫咪｜规格：3.8L/袋\n提示：铺 5-7cm，每日铲除结团，两周整体换砂。',35.00,180,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/7f60ccad-55de-4fcf-be03-352cf97f315a.png',8,6,1,0,'2026-10-14 20:55:56','2026-11-14 15:46:12'),(86,'猫咪化毛膏','猫咪化毛膏，帮助排出吞下的毛球。\n· 润滑肠道，毛球随粪便排出而不是吐在地上\n· 麦芽口味，多数猫愿意直接舔\n· 换毛季或长毛猫建议定期喂\n适用：6 月龄以上猫咪｜规格：120g/支\n提示：零食不超过每日热量 10%，开封后尽快食用。',38.00,180,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/0fcd5c1a-47ce-43a1-a3db-b17856e4952f.png',1,2,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(87,'狗狗磨牙棒 混合口味','混合口味磨牙棒，洁齿和奖励两用。\n· 韧性足，中小型犬能啃上一阵\n· 表面纹理摩擦牙面，带走软垢\n· 多口味混装，不容易吃腻\n适用：3 月龄以上犬只｜规格：约 10cm×20 根\n提示：玩耍时请在旁陪同，破损后立即停止使用。',25.00,220,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/880f880a-d70e-414d-9ea0-e9739de2ab79.png',1,6,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(88,'宠物鱼油 美毛','宠物鱼油，美毛护肤的日常补充。\n· Omega-3 含量高，改善毛发干枯和皮屑\n· 按压泵头设计，按体重挤几泵，不用数胶囊\n· 液体有腥味，拌罐头里接受度较高\n适用：3 月龄以上猫犬｜规格：250ml/瓶\n提示：零食不超过每日热量 10%，开封后尽快食用。',68.00,140,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/6dd7a445-916e-4a8a-b615-5f7406125750.png',1,8,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(89,'狗狗零食大礼包','零食大礼包，多种零食一次凑齐。\n· 肉干、磨牙棒、冻干混装，口味不重样\n· 按比例搭配，训练奖励和日常解馋都够用\n· 礼盒装，送养宠的朋友也拿得出手\n适用：3 月龄以上犬只｜规格：组合装约 1kg\n提示：零食不超过每日热量 10%，开封后尽快食用。',88.00,100,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/fe2bab3a-3bfd-49f0-8efb-e7d1db7cc5b8.png',1,14,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(90,'猫咪营养膏','猫咪营养膏，体弱、挑食、术后补充能量。\n· 高能量糊状，吃不下饭时抹在爪子上也能舔进去\n· 含多种维生素与微量元素，短期补充够用\n· 管装挤压，喂起来不用灌药器\n适用：幼猫 / 老年猫 / 术后猫｜规格：120g/支\n提示：零食不超过每日热量 10%，开封后尽快食用。',42.00,160,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/ee8e2c56-22eb-4c23-a423-b7052060519c.png',1,2,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(91,'冻干三文鱼块','冻干三文鱼块，猫咪的美毛零食。\n· 整块鱼肉冻干，Omega 含量比肉干高\n· 酥脆好咬，猫能自己嚼碎\n· 可掰碎拌粮，提高整餐适口性\n适用：3 月龄以上猫咪｜规格：100g/罐\n提示：零食不超过每日热量 10%，开封后尽快食用。',49.00,130,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/0fcd5c1a-47ce-43a1-a3db-b17856e4952f.png',1,6,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(92,'狗狗牛肉粒 500g','狗狗牛肉粒，高蛋白训练奖励。\n· 纯牛肉工艺，撕开有肉丝，不是淀粉压制\n· 颗粒小，训练时一口一个，不打断节奏\n· 500g 大包装，日常奖励够用很久\n适用：3 月龄以上犬只｜规格：500g/袋\n提示：零食不超过每日热量 10%，开封后尽快食用。',35.00,200,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/880f880a-d70e-414d-9ea0-e9739de2ab79.png',1,8,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(93,'宠物电解质水','宠物电解质水，运动后、天热时补水。\n· 补充出汗和喘息流失的电解质，比白水恢复快\n· 单瓶即饮，出门遛狗、爬山带着方便\n· 无糖配方，不会额外增加热量\n适用：3 月龄以上猫犬｜规格：250ml×6 瓶\n提示：请按说明使用，出现不适请停止使用。',28.00,150,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/6dd7a445-916e-4a8a-b615-5f7406125750.png',1,14,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(94,'猫咪湿粮包 混合口味','猫咪湿粮包，一餐一包，新鲜不剩。\n· 独立小包，开封即食，不用开罐冷藏\n· 含水量高，帮助不爱喝水的猫补充水分\n· 多口味轮换，挑食猫也有得选\n适用：3 月龄以上猫咪｜规格：85g×12 包\n提示：换粮请按 7 天过渡，开封后密封避光保存。',56.00,170,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/fe2bab3a-3bfd-49f0-8efb-e7d1db7cc5b8.png',1,2,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(95,'狗狗鸡胸肉干','狗狗鸡胸肉干，纯肉低脂零食。\n· 整块鸡胸切片烘干，成分只有肉\n· 低脂高蛋白，控体重的狗也能吃\n· 撕成小块作训练奖励，一袋能用很久\n适用：3 月龄以上犬只｜规格：300g/袋\n提示：零食不超过每日热量 10%，开封后尽快食用。',32.00,190,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/ee8e2c56-22eb-4c23-a423-b7052060519c.png',1,6,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(96,'宠物双碗架 可调高度','可调高度双碗架，护颈椎防打翻。\n· 高度可调，大型犬不用低头驼背吃饭\n· 碗体卡在架子里，吃到一半也推翻不了\n· 架下留空，洒出来的粮好收拾\n适用：猫犬通用｜规格：双碗 + 可调架\n提示：请按说明使用，出现不适请停止使用。',49.00,120,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/b40970b1-6386-42f4-aee8-e9b9ebc9fca3.png',2,8,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(97,'宠物洗澡刷','洗澡刷，深层清洁兼按摩。\n· 硅胶软齿，边洗边梳理，浮毛一起带走\n· 手柄带防滑纹，手心打湿也握得住\n· 猫狗都适用，怕水的猫也能快速洗完\n适用：猫犬通用｜规格：1 个装\n提示：请按说明使用，出现不适请停止使用。',22.00,140,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/d6f721fc-6890-465a-acf3-de75b7e1152c.png',2,14,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(98,'宠物剃毛器','宠物剃毛器，家用局部修剪。\n· 静音电机，比人用理发器声音小，猫狗不炸毛\n· 陶瓷刀头，贴着皮肤推也不容易发烫\n· 适合修脚底毛、肛门周围和局部打结\n适用：猫犬通用｜规格：含 2 个限位梳\n提示：请按说明使用，出现不适请停止使用。',79.00,80,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/bef0d314-be04-4105-b9ea-e334172b6d2b.png',2,2,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(99,'宠物牙刷套装','牙刷套装，牙膏牙刷一次配齐。\n· 指套刷和长柄刷都附，按猫狗接受度选\n· 宠物专用牙膏可吞咽，不用漱口\n· 斜角刷头，后槽牙也够得到\n适用：猫犬通用｜规格：2 刷 + 1 牙膏\n提示：请按说明使用，出现不适请停止使用。',26.00,160,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/71d049c4-ff1a-463e-ab7a-1669b1ee3007.png',2,6,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(100,'宠物伊丽莎白圈','软布伊丽莎白圈，术后防舔。\n· 软布材质，戴着能正常吃饭喝水、睡觉\n· 不影响视线，猫狗不容易应激\n· 魔术贴调节，脖围大小都能用\n适用：猫犬通用｜规格：S/M/L 可选\n提示：请按说明使用，出现不适请停止使用。',18.00,200,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/b40970b1-6386-42f4-aee8-e9b9ebc9fca3.png',2,8,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(101,'宠物猫包 太空舱','太空舱猫包，透明视窗透气出行。\n· 大面积透明罩，猫能看到外面，减少应激\n· 侧面与顶部有透气网，夏天不闷\n· 可背可提，坐地铁、打车都方便\n适用：8kg 内猫咪 / 小型犬｜规格：约 40×30×30cm\n提示：请按说明使用，出现不适请停止使用。',89.00,70,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/d6f721fc-6890-465a-acf3-de75b7e1152c.png',2,14,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(102,'宠物防滑袜','宠物防滑袜，保护地板也保护爪垫。\n· 底部硅胶点，跑起来不打滑，老犬关节更安全\n· 防抓地板，木地板不留划痕\n· 冬天还能防冰面冻爪\n适用：猫犬通用｜规格：4 只/套\n提示：首次使用先短时间试穿，观察是否排斥。',16.00,180,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/bef0d314-be04-4105-b9ea-e334172b6d2b.png',2,2,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(103,'宠物拾便袋','可降解拾便袋，遛狗随身带。\n· 一抽一件，挂在牵引绳上就能带走\n· 可降解材质，扔进垃圾桶负担小\n· 加厚不易破，捏起来不心虚\n适用：所有犬只｜规格：15 只/卷 ×4 卷\n提示：请按说明使用，出现不适请停止使用。',12.00,300,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/71d049c4-ff1a-463e-ab7a-1669b1ee3007.png',2,6,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(104,'宠物湿巾 100片','宠物湿巾，擦爪子擦嘴都行。\n· 无酒精无香精，舔到也不刺激\n· 加厚无纺布，擦脚底泥巴不掉屑\n· 100 片大包装，遛狗回来随手抽一张\n适用：猫犬通用｜规格：100 片/包\n提示：请按说明使用，出现不适请停止使用。',19.00,250,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/b40970b1-6386-42f4-aee8-e9b9ebc9fca3.png',2,8,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(105,'智能宠物摄像头','智能宠物摄像头，上班时也能看见它。\n· 手机远程看画面，双向语音能安抚分离焦虑\n· 支持定时投食，加班晚了也不耽误饭点\n· 夜视模式，晚上关灯也能看清\n适用：猫犬通用｜规格：1080P / 支持 2.4G WiFi\n提示：请按说明使用，出现不适请停止使用。',299.00,45,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/d6f721fc-6890-465a-acf3-de75b7e1152c.png',2,14,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(106,'猫咪蹭痒器 墙贴','墙贴式蹭痒器，猫自己就能梳毛解痒。\n· 背面自粘或螺丝固定，贴在猫常经过的墙角就行\n· 刷毛软硬适中，猫蹭上去顺带带走浮毛\n· 解放双手，没空陪玩时它也能自己消遣\n适用：全阶段猫咪｜规格：约 20×10cm\n提示：玩耍时请在旁陪同，破损后立即停止使用。',15.00,200,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/49a4ec96-e5ed-4a99-9a53-8b43f6cc26e0.png',3,2,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(107,'狗狗拔河绳','拔河绳，主人和狗互动的经典款。\n· 多股棉绳编织，猛拽不容易断\n· 两端打结，狗咬得住，人也握得牢\n· 拉扯过程顺便摩擦牙面，洁齿效果不错\n适用：中型犬到大型犬｜规格：长约 40cm\n提示：玩耍时请在旁陪同，破损后立即停止使用。',20.00,150,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/c7ad3d6a-c00d-476f-871b-ce8cd1821cc5.png',3,6,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(108,'宠物自动逗猫球','自动逗猫球，会滚动还会发光。\n· 遇到障碍自动转向，不会卡在墙角原地转\n· 内置灯效，晚上关灯后猫更兴奋\n· USB 充电，不用一直换电池\n适用：全阶段猫咪｜规格：直径约 9cm\n提示：玩耍时请在旁陪同，破损后立即停止使用。',45.00,80,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/49a4ec96-e5ed-4a99-9a53-8b43f6cc26e0.png',3,8,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(109,'猫咪木天蓼棒','木天蓼棒，天然洁齿加猫薄荷效果。\n· 天然木天蓼枝干，猫啃咬时有类似薄荷的反应\n· 纤维质地耐磨，边咬边蹭牙面\n· 可挂可放，玩法随意\n适用：6 月龄以上猫咪｜规格：3 根/袋\n提示：玩耍时请在旁陪同，破损后立即停止使用。',10.00,300,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/c7ad3d6a-c00d-476f-871b-ce8cd1821cc5.png',3,14,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(110,'狗狗益智嗅闻垫','益智嗅闻垫，藏食寻宝消耗精力。\n· 多层布条结构，把零食藏进去让狗用鼻子找\n· 一顿饭能玩十几分钟，比直接倒碗里累得多\n· 可机洗，脏了直接丢洗衣机\n适用：中小型犬 / 猫咪｜规格：约 50×50cm\n提示：玩耍时请在旁陪同，破损后立即停止使用。',35.00,110,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/49a4ec96-e5ed-4a99-9a53-8b43f6cc26e0.png',3,2,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(111,'宠物泡泡机','宠物泡泡机，无毒泡泡追着玩。\n· 专用泡泡液，成分温和，舔到也不用紧张\n· 连续出泡，狗能追着跑上好一阵\n· 户外放电神器，运动量大又下雨天出不去时很顶用\n适用：猫犬通用｜规格：含 1 瓶泡泡液\n提示：玩耍时请在旁陪同，破损后立即停止使用。',38.00,90,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/c7ad3d6a-c00d-476f-871b-ce8cd1821cc5.png',3,6,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(112,'猫咪隧道+帐篷组合','隧道加帐篷组合，猫的私人游乐场。\n· 三段自由拼接，通道、帐篷、绕圈都能搭\n· 折叠收纳扁平，不用时塞柜子缝\n· 内壁响纸，猫钻进去越玩越上头\n适用：全阶段猫咪｜规格：三件套\n提示：玩耍时请在旁陪同，破损后立即停止使用。',68.00,60,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/49a4ec96-e5ed-4a99-9a53-8b43f6cc26e0.png',3,8,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(113,'狗狗弹力拉扯球','弹力拉扯球，带绳设计方便远距离互动。\n· 高弹橡胶，被拽开也能回弹，玩起来有来有回\n· 带绳甩出去，不用蹲着捡球\n· 表面纹理，咬着有一定摩擦力\n适用：中小型犬｜规格：球径约 7cm + 绳\n提示：玩耍时请在旁陪同，破损后立即停止使用。',18.00,140,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/c7ad3d6a-c00d-476f-871b-ce8cd1821cc5.png',3,14,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(114,'猫咪电子老鼠','电子老鼠，会跑会停的仿真玩具。\n· 跑动路线随机，遇到障碍会转向，不像固定轨道\n· 体积小，猫叼着、拍着都自然\n· 充电式，不用频繁换电池\n适用：全阶段猫咪｜规格：约 12cm\n提示：玩耍时请在旁陪同，破损后立即停止使用。',32.00,100,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/49a4ec96-e5ed-4a99-9a53-8b43f6cc26e0.png',3,2,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(115,'宠物趣味转盘','趣味转盘，藏食益智、防止狼吞虎咽。\n· 多层转盘，需要拨动才掉粮，吃一顿要动脑\n· 可调难度，按猫狗熟练度加减阻力\n· 拆开可洗，边角不藏粮渣\n适用：猫犬通用｜规格：直径约 25cm\n提示：玩耍时请在旁陪同，破损后立即停止使用。',42.00,85,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/c7ad3d6a-c00d-476f-871b-ce8cd1821cc5.png',3,6,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(116,'宠物耳螨滴剂','耳螨滴剂，猫狗通用，止痒为主。\n· 滴入耳道后揉耳根，软化耳垢并抑制螨虫\n· 对频繁甩头、抓耳、耳道有黑褐色分泌物的情况适用\n· 需按疗程使用，症状消失后再巩固几天\n适用：2 月龄以上猫犬｜规格：30ml/瓶\n提示：属护理或保健用品，不能替代兽医诊疗，症状持续请就医。',45.00,130,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/9842cfc8-e17b-4b91-8bf3-4af94f7410f1.png',4,8,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(117,'宠物钙片 200片','宠物钙片，幼宠成长与孕哺期补钙。\n· 钙磷配比接近需求，单纯补钙不容易失衡\n· 片剂可掰，按体重分次给\n· 有肉味，可直接当零食喂\n适用：幼犬幼猫 / 孕哺期母犬母猫｜规格：200 片/瓶\n提示：属护理或保健用品，不能替代兽医诊疗，症状持续请就医。',55.00,120,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/9842cfc8-e17b-4b91-8bf3-4af94f7410f1.png',4,14,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(118,'宠物皮肤病喷剂','皮肤问题喷剂，针对真菌细菌引起的瘙痒。\n· 局部喷雾，患处直接给药，不用全身用药\n· 对掉毛、红疹、结痂的局部处理有帮助\n· 配合伊丽莎白圈使用，避免舔舐影响效果\n适用：猫犬通用｜规格：60ml/瓶\n提示：属护理或保健用品，不能替代兽医诊疗，症状持续请就医。',48.00,140,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/9842cfc8-e17b-4b91-8bf3-4af94f7410f1.png',4,2,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(119,'宠物驱虫项圈','驱虫项圈，长效防护，适合日常预防。\n· 戴上后药物缓慢释放，覆盖跳蚤蜱虫\n· 一项圈约 8 个月，比按月滴药省事\n· 防水设计，洗澡、淋雨不影响\n适用：3 月龄以上猫犬｜规格：1 条/盒\n提示：属护理或保健用品，不能替代兽医诊疗，症状持续请就医。',68.00,90,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/9842cfc8-e17b-4b91-8bf3-4af94f7410f1.png',4,6,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(120,'宠物口腔消炎喷雾','口腔消炎喷雾，口臭、牙龈红肿时用。\n· 直接喷在牙龈和口腔内侧，不用刷牙也能上药\n· 对牙结石引起的口臭和牙龈炎有缓解作用\n· 长期用建议配合洁牙工具，单靠喷雾治标\n适用：6 月龄以上猫犬｜规格：50ml/瓶\n提示：属护理或保健用品，不能替代兽医诊疗，症状持续请就医。',39.00,160,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/9842cfc8-e17b-4b91-8bf3-4af94f7410f1.png',4,8,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(121,'宠物关节养护片','关节养护片，葡萄糖胺加软骨素。\n· 针对老年犬、大型犬的关节磨损做日常养护\n· 需要连续吃一段时间才看得出上下楼的变化\n· 片剂可掰碎拌粮，味道不冲\n适用：成年犬 / 老年犬｜规格：120 片/瓶\n提示：属护理或保健用品，不能替代兽医诊疗，症状持续请就医。',75.00,80,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/9842cfc8-e17b-4b91-8bf3-4af94f7410f1.png',4,14,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(122,'宠物止泻药','止泻药，肠胃不适时的应急用品。\n· 针对吃坏东西、换粮引起的单纯性腹泻\n· 小剂量分装，按体重给药好控制\n· 仅作应急，腹泻超过两天或带血须就医\n适用：3 月龄以上猫犬｜规格：10 片/盒\n提示：属护理或保健用品，不能替代兽医诊疗，症状持续请就医。',28.00,200,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/9842cfc8-e17b-4b91-8bf3-4af94f7410f1.png',4,2,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(123,'宠物体温计','电子体温计，几秒出结果。\n· 软头设计，测量时宠物不适感小\n· 数字显示，夜间也能看清\n· 可测肛温与腋温，日常监测发烧很方便\n适用：猫犬通用｜规格：1 支装\n提示：属护理或保健用品，不能替代兽医诊疗，症状持续请就医。',22.00,180,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/9842cfc8-e17b-4b91-8bf3-4af94f7410f1.png',4,6,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(124,'宠物碘伏棉签','碘伏棉签，独立包装的外伤消毒件。\n· 一掰即用，药液直接流到棉头，不用另倒\n· 单支独立包装，外出随身带也卫生\n· 适合擦伤、剪指甲剪出血、局部消毒\n适用：猫犬通用｜规格：50 支/盒\n提示：属护理或保健用品，不能替代兽医诊疗，症状持续请就医。',15.00,250,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/9842cfc8-e17b-4b91-8bf3-4af94f7410f1.png',4,8,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(125,'宠物免疫力提升液','免疫力提升液，抗应激、体弱期补充。\n· 搬家、寄养、术后等应激场景提前几天用\n· 液体好吸收，滴管直接喂或拌粮\n· 不是药，属于日常营养补充\n适用：3 月龄以上猫犬｜规格：50ml/瓶\n提示：属护理或保健用品，不能替代兽医诊疗，症状持续请就医。',58.00,100,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/9842cfc8-e17b-4b91-8bf3-4af94f7410f1.png',4,14,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(126,'比熊专用狗粮','比熊专用粮，盯着泪痕和白色毛发。\n· 低敏蛋白源，减少眼周分泌物染色\n· 小颗粒，比熊的小嘴咬得动不塞牙\n· 添加美毛成分，白毛更亮不容易发黄\n适用：比熊 / 小型犬｜规格：2.5kg/袋\n提示：换粮请按 7 天过渡，开封后密封避光保存。',148.00,90,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/b631cece-76b2-4d1b-ae9f-d24b061542ee.png',5,2,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(127,'柯基专用狗粮','柯基专用粮，低脂配方控制体重。\n· 柯基腿短腰长，控制体重就是保护脊椎\n· 脂肪含量降低，室内活动少也不容易胖\n· 颗粒大小适中，短腿低头吃饭也不费劲\n适用：柯基 / 中小型犬｜规格：2.5kg/袋\n提示：换粮请按 7 天过渡，开封后密封避光保存。',168.00,85,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/4afd056e-e7bd-432c-a840-49f9ac553006.jpg',5,6,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(128,'哈士奇专用狗粮','哈士奇专用粮，高能量支撑大运动量。\n· 蛋白与脂肪双高，拉雪橇、长跑后恢复快\n· 大颗粒，哈士奇这种吃法不容易狼吞\n· 添加毛发营养，换毛季掉毛更整齐\n适用：哈士奇 / 中大型犬｜规格：10kg/袋\n提示：换粮请按 7 天过渡，开封后密封避光保存。',188.00,70,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/1daa8535-84a9-49db-a3b7-20a3aa76ddf9.jpg',5,8,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(129,'法斗专用狗粮','法斗专用粮，敏感肠胃的低敏方案。\n· 单一动物蛋白，减少食物过敏引起的软便腹胀\n· 颗粒做成扁圆状，短鼻犬叼取更容易\n· 添加益生菌，法斗常见的肠胃胀气有所缓解\n适用：法斗 / 短鼻犬｜规格：2kg/袋\n提示：换粮请按 7 天过渡，开封后密封避光保存。',158.00,80,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/d76bb68d-2478-433b-aab2-8eab5bfd31d7.jpg',5,14,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(130,'边牧专用狗粮','边牧运动型粮，高能高蛋白配方。\n· 边牧活动量大，脂肪供能比例更高\n· 添加关节与肌肉养护成分，跑跳后恢复快\n· 颗粒偏大，逼着它多嚼，避免吃太快\n适用：边牧 / 中大型运动犬｜规格：10kg/袋\n提示：换粮请按 7 天过渡，开封后密封避光保存。',198.00,65,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/b631cece-76b2-4d1b-ae9f-d24b061542ee.png',5,2,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(131,'雪纳瑞专用狗粮','雪纳瑞专用粮，皮肤敏感配方。\n· 添加 Omega 与锌，缓解雪纳瑞常见的皮肤干痒\n· 低敏蛋白源，减少红疹反复\n· 小颗粒，嘴边毛不容易沾粮\n适用：雪纳瑞 / 小型犬｜规格：2.5kg/袋\n提示：换粮请按 7 天过渡，开封后密封避光保存。',138.00,75,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/4afd056e-e7bd-432c-a840-49f9ac553006.jpg',5,6,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(132,'萨摩耶专用狗粮','萨摩耶专用粮，美毛亮白配方。\n· 高蛋白配比，支撑萨摩耶的体型与毛量\n· 添加亮毛成分，白毛不容易发黄发灰\n· 大颗粒，厚毛大狗吃起来利索\n适用：萨摩耶 / 大型长毛犬｜规格：10kg/袋\n提示：换粮请按 7 天过渡，开封后密封避光保存。',178.00,60,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/1daa8535-84a9-49db-a3b7-20a3aa76ddf9.jpg',5,8,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(133,'小型犬通用狗粮 2.5kg','小型犬通用粮，全品种都能吃的基础款。\n· 不挑品种，泰迪、博美、吉娃娃都适用\n· 小颗粒，小嘴咬起来省力\n· 2.5kg 中等包装，单犬家庭一个月左右吃完\n适用：小型犬全阶段｜规格：2.5kg/袋\n提示：换粮请按 7 天过渡，开封后密封避光保存。',89.00,120,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/d76bb68d-2478-433b-aab2-8eab5bfd31d7.jpg',5,14,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(134,'全价天然狗粮 鸡肉味 15kg','全价天然狗粮，鸡肉味大包装，多犬家庭实惠款。\n· 全价配方，单喂这一种营养就够，不用额外补\n· 天然原料为主，没有人工色素\n· 15kg 大袋，两只狗的家里也够吃一个月\n适用：全阶段犬只｜规格：15kg/袋\n提示：换粮请按 7 天过渡，开封后密封避光保存。',328.00,50,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/b631cece-76b2-4d1b-ae9f-d24b061542ee.png',5,2,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(135,'无谷狗粮 低敏','无谷低敏狗粮，肠胃敏感犬的首选。\n· 不含玉米小麦，减少谷物不耐受引起的软便\n· 单一动物蛋白，过敏源清晰好排查\n· 全阶段配方，换粮期也更好过渡\n适用：肠胃敏感犬 / 全阶段｜规格：5kg/袋\n提示：换粮请按 7 天过渡，开封后密封避光保存。',148.00,95,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/4afd056e-e7bd-432c-a840-49f9ac553006.jpg',5,6,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(136,'英短专用猫粮','英短专用粮，肌肉养护是重点。\n· 蛋白比例偏高，维持英短厚实的肌肉感\n· 添加化毛成分，短毛也会吞毛，换毛季有用\n· 颗粒偏大，圆脸猫吃起来不容易掉渣\n适用：1 岁以上英短 / 短毛猫｜规格：2kg/袋\n提示：换粮请按 7 天过渡，开封后密封避光保存。',189.00,70,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/8239491b-1342-40a3-9705-d50d85b16c59.png',6,8,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(137,'加菲猫专用猫粮','加菲专用粮，扁脸猫的进食友好设计。\n· 颗粒做成扁平状，扁脸猫不用深碗也能叼住\n· 蛋白与脂肪配比适中，室内猫不容易发胖\n· 添加泪痕管理成分，减少眼周染色\n适用：1 岁以上加菲 / 扁脸猫｜规格：2kg/袋\n提示：换粮请按 7 天过渡，开封后密封避光保存。',208.00,55,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/f9276034-fa3c-4d3f-8f3b-6f0c91573866.png',6,14,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(138,'暹罗猫专用猫粮','暹罗专用粮，体态管理配方。\n· 暹罗代谢快、体型瘦长，热量密度做得更高\n· 高蛋白支撑肌肉线条，不至于越养越单薄\n· 颗粒适中，细长脸型也方便叼取\n适用：1 岁以上暹罗 / 东方体型猫｜规格：2kg/袋\n提示：换粮请按 7 天过渡，开封后密封避光保存。',178.00,65,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/b4cb33e0-92db-493f-91d3-3adc8242a1f5.png',6,2,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(139,'缅因猫专用猫粮','缅因专用粮，大型猫的高能配方。\n· 缅因体型大、生长周期长，蛋白与热量都给得足\n· 添加关节养护成分，大体重猫的关节压力更小\n· 大颗粒设计，符合缅因的大嘴和咬合\n适用：1 岁以上缅因 / 大型猫｜规格：3kg/袋\n提示：换粮请按 7 天过渡，开封后密封避光保存。',238.00,50,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/67070844-b180-425b-a46c-f0262329ad5e.png',6,6,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(140,'全价天然猫粮 鱼肉味 10kg','全价天然猫粮，鱼肉味大包装。\n· 鱼肉蛋白为主，氨基酸结构接近猫的天然食谱\n· 全价配方，单喂这一种营养就够\n· 10kg 大袋，多猫家庭一个月不用补货\n适用：全阶段猫咪｜规格：10kg/袋\n提示：换粮请按 7 天过渡，开封后密封避光保存。',288.00,45,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/8239491b-1342-40a3-9705-d50d85b16c59.png',6,8,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(141,'幼猫奶糕粮 1.5kg','幼猫奶糕粮，离乳期的过渡主食。\n· 颗粒小且易泡软，断奶后牙龈敏感也能吃\n· 高热量高蛋白，支撑快速生长期\n· 可拌羊奶粉调成糊状，过渡更平缓\n适用：1-4 月龄幼猫｜规格：1.5kg/袋\n提示：换粮请按 7 天过渡，开封后密封避光保存。',108.00,100,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/f9276034-fa3c-4d3f-8f3b-6f0c91573866.png',6,14,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(142,'成猫美毛猫粮','成猫美毛猫粮，深海鱼 Omega 配方。\n· Omega-3 含量高，改善毛发干枯和皮屑\n· 蛋白来源以鱼为主，适口性好\n· 长期吃毛色更亮，掉毛量也会减少一点\n适用：1 岁以上成猫｜规格：2kg/袋\n提示：换粮请按 7 天过渡，开封后密封避光保存。',158.00,80,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/b4cb33e0-92db-493f-91d3-3adc8242a1f5.png',6,2,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(143,'室内猫专用粮','室内猫专用粮，控毛球、控体重。\n· 室内猫运动少，脂肪含量做了下调\n· 添加膳食纤维，帮助毛球随粪便排出\n· 颗粒大小适中，吃得不急\n适用：1 岁以上室内猫｜规格：2kg/袋\n提示：换粮请按 7 天过渡，开封后密封避光保存。',135.00,85,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/67070844-b180-425b-a46c-f0262329ad5e.png',6,6,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(144,'冻干生骨肉猫粮','冻干生骨肉猫粮，高肉含量还原天性。\n· 肉、骨、内脏按比例配，接近猫的自然食谱\n· 冻干工艺保留营养，复水后更接近鲜食口感\n· 高蛋白低碳水，体型和毛色都更稳\n适用：3 月龄以上猫咪｜规格：1kg/袋\n提示：换粮请按 7 天过渡，开封后密封避光保存。',198.00,60,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/8239491b-1342-40a3-9705-d50d85b16c59.png',6,8,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(145,'老龄猫易消化猫粮','老龄猫易消化粮，7 岁以上专研。\n· 蛋白做了易消化处理，老猫吸收率更高\n· 颗粒偏软偏小，牙口不好也咬得动\n· 添加关节与肾脏养护配方，老年猫常见问题提前照顾\n适用：7 岁以上猫咪｜规格：2kg/袋\n提示：换粮请按 7 天过渡，开封后密封避光保存。',168.00,55,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/f9276034-fa3c-4d3f-8f3b-6f0c91573866.png',6,14,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(146,'宠物沙发窝 皮质','皮质沙发窝，颜值和清洁度都在线。\n· 皮质面料，擦一下就干净，狗毛不往里钻\n· 靠背有支撑，狗能趴着也能靠着\n· 防水防污，吐毛球、洒水都好处理\n适用：中小型犬 / 猫咪｜规格：约 60×45cm\n提示：建议定期水洗或擦拭，阴干避免暴晒。',138.00,50,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/01d035f7-03d9-4a25-9138-187397189bd1.png',7,2,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(147,'狗狗行军床 透气','狗狗行军床，离地通风防潮。\n· 床面离地，梅雨季、地暖房里都不闷不潮\n· 网布面料透气，夏天睡着不粘身\n· 金属骨架承重好，大型犬跳上去也不塌\n适用：中型犬到大型犬｜规格：约 90×60cm\n提示：建议定期水洗或擦拭，阴干避免暴晒。',108.00,55,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/a27fd4e1-8212-4198-8d69-03262d0e3b4e.png',7,6,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(148,'宠物凉席窝 夏季','夏季凉席窝，冰凉面料降温。\n· 接触面自带凉感，猫狗趴上去明显愿意多待\n· 开空调时也不用担心肚子着凉，凉而不冰\n· 可擦洗，汗渍和口水一擦就掉\n适用：猫犬通用｜规格：约 60×45cm\n提示：建议定期水洗或擦拭，阴干避免暴晒。',48.00,120,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/35146308-725b-4893-ad7a-a3effc2a7889.png',7,8,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(149,'狗狗蒙古包窝','蒙古包狗窝，封闭保暖的冬季款。\n· 圆顶封闭结构，挡风又挡光，狗睡得更沉\n· 内部空间够翻身的，不是硬塞进去那种\n· 顶盖可翻起，热的时候能敞开\n适用：中小型犬 / 猫咪｜规格：约 50×50cm\n提示：建议定期水洗或擦拭，阴干避免暴晒。',88.00,70,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/01d035f7-03d9-4a25-9138-187397189bd1.png',7,14,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(150,'宠物出行垫 车载','车载出行垫，后座铺满防脏。\n· 防水防刮面料，泥爪子踩上去也好清理\n· 带固定扣，急刹时不至于整片滑动\n· 可折叠，收起来塞后备箱不占地方\n适用：中小型犬 / 猫咪｜规格：约 120×70cm\n提示：建议定期水洗或擦拭，阴干避免暴晒。',78.00,65,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/a27fd4e1-8212-4198-8d69-03262d0e3b4e.png',7,2,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(151,'狗狗防滑垫 客厅','客厅防滑垫，大面积防水耐磨。\n· 底背防滑，老犬在瓷砖上不容易劈叉\n· 表面耐磨，爪子刨几下不起毛\n· 可裁剪，按客厅尺寸自己修边\n适用：猫犬通用｜规格：约 150×100cm\n提示：建议定期水洗或擦拭，阴干避免暴晒。',55.00,90,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/35146308-725b-4893-ad7a-a3effc2a7889.png',7,6,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(152,'宠物午睡垫 加绒','加绒午睡垫，柔软亲肤四季可用。\n· 短绒面，猫直接踩奶也不会扎\n· 轻薄好挪，沙发、地板、阳台随手一放\n· 可机洗，日常打理省事\n适用：猫犬通用｜规格：约 60×45cm\n提示：建议定期水洗或擦拭，阴干避免暴晒。',38.00,150,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/01d035f7-03d9-4a25-9138-187397189bd1.png',7,8,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(153,'宠物行军床 大号','大号行军床，大型犬专用透气床。\n· 加大床面，金毛、阿拉斯加也能整只趴开\n· 离地设计防潮隔凉，关节不好的狗起身更轻松\n· 骨架承重强，两只中型犬一起上也稳\n适用：大型犬｜规格：约 110×75cm\n提示：建议定期水洗或擦拭，阴干避免暴晒。',148.00,40,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/a27fd4e1-8212-4198-8d69-03262d0e3b4e.png',7,14,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(154,'狗狗保暖毯','狗狗保暖毯，毛绒双面机洗不缩。\n· 双面绒，铺窝、盖身、垫车座都能用\n· 机洗不缩水不起球，脏了直接丢洗衣机\n· 轻便好折叠，出门带着也不占地方\n适用：猫犬通用｜规格：约 100×70cm\n提示：建议定期水洗或擦拭，阴干避免暴晒。',32.00,180,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/35146308-725b-4893-ad7a-a3effc2a7889.png',7,2,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(155,'宠物沙发罩 防刮款','防刮沙发罩，保护沙发不被刨。\n· 加厚耐磨面料，猫抓狗刨不容易破\n· 防水层，洒水、尿渍不渗进沙发里\n· 松紧边固定，狗在上面打滚也不跑位\n适用：猫犬通用｜规格：单人 / 三人位可选\n提示：建议定期水洗或擦拭，阴干避免暴晒。',68.00,85,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/01d035f7-03d9-4a25-9138-187397189bd1.png',7,6,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(156,'活性炭除臭猫砂','活性炭除臭猫砂，主打吸味低尘。\n· 添加活性炭颗粒，氨味吸附比普通砂明显\n· 结团紧实，铲的时候不碎成渣\n· 粉尘低，猫刨砂时不扬灰\n适用：全阶段猫咪｜规格：6L/袋\n提示：铺 5-7cm，每日铲除结团，两周整体换砂。',42.00,190,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/7f60ccad-55de-4fcf-be03-352cf97f315a.png',8,8,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(157,'绿茶味豆腐猫砂','绿茶味豆腐猫砂，天然清香结团快。\n· 植物纤维原料，可少量分批冲厕所\n· 绿茶香型清淡，不是浓香精味\n· 结团快，铲屎不粘底\n适用：全阶段猫咪｜规格：6L/袋\n提示：铺 5-7cm，每日铲除结团，两周整体换砂。',38.00,180,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/7f60ccad-55de-4fcf-be03-352cf97f315a.png',8,14,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(158,'原味植物猫砂','原味植物猫砂，玉米粉基底可冲厕。\n· 无香精，对气味敏感的猫和人都友好\n· 遇尿成团，铲起来是整块不掉渣\n· 可降解，冲厕或堆肥都行\n适用：全阶段猫咪｜规格：6L/袋\n提示：铺 5-7cm，每日铲除结团，两周整体换砂。',35.00,200,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/7f60ccad-55de-4fcf-be03-352cf97f315a.png',8,2,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(159,'薰衣草味混合猫砂','薰衣草混合猫砂，除臭留香不飞尘。\n· 豆腐砂混膨润土，兼顾结团和吸味\n· 薰衣草香型，掩盖异味而不冲鼻\n· 颗粒做了除尘处理，倒砂不扬灰\n适用：全阶段猫咪｜规格：6L/袋\n提示：铺 5-7cm，每日铲除结团，两周整体换砂。',48.00,160,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/7f60ccad-55de-4fcf-be03-352cf97f315a.png',8,6,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(160,'矿土猫砂 10kg','矿土猫砂，脚感接近天然砂。\n· 颗粒粗细接近野外砂土，换砂时猫不抗拒\n· 结团硬实，铲屎不散\n· 10kg 大袋，多猫家庭更划算\n适用：全阶段猫咪｜规格：10kg/袋\n提示：铺 5-7cm，每日铲除结团，两周整体换砂。',55.00,120,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/7f60ccad-55de-4fcf-be03-352cf97f315a.png',8,8,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(161,'低尘膨润土猫砂','低尘膨润土猫砂，结团紧实不易散。\n· 除尘工艺到位，倒砂时几乎看不到白烟\n· 成团后有硬度，铲起来不粘铲\n· 单袋便宜，日常替换成本低\n适用：全阶段猫咪｜规格：10L/袋\n提示：铺 5-7cm，每日铲除结团，两周整体换砂。',29.00,220,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/7f60ccad-55de-4fcf-be03-352cf97f315a.png',8,14,1,0,'2026-10-14 21:07:01','2026-11-15 14:34:37'),(162,'猫砂伴侣 除臭珠','猫砂伴侣除臭珠，洒进猫砂里锁味。\n· 颗粒混进猫砂，遇到尿味吸附而不是遮盖\n· 每次铲完撒一把，能明显延长整盆换砂周期\n· 无香型可选，气味敏感的猫也能用\n适用：全阶段猫咪｜规格：500g/瓶\n提示：铺 5-7cm，每日铲除结团，两周整体换砂。',25.00,250,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/7f60ccad-55de-4fcf-be03-352cf97f315a.png',8,2,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(163,'自动猫砂盆专用砂','自动猫砂盆专用砂，细颗粒不卡机。\n· 颗粒细且均匀，过筛时不堵滚筒缝隙\n· 结团快，机器旋转前就已经成型\n· 低粉尘，不至于糊住传感器\n适用：自动猫砂盆用户｜规格：6L/袋\n提示：铺 5-7cm，每日铲除结团，两周整体换砂。',68.00,90,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/7f60ccad-55de-4fcf-be03-352cf97f315a.png',8,6,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(164,'环保再生猫砂','环保再生猫砂，回收材料制成。\n· 原料来自回收纸纤维，废弃后降解更快\n· 吸味能力不输普通豆腐砂\n· 结团完整，铲起来不碎\n适用：全阶段猫咪｜规格：6L/袋\n提示：铺 5-7cm，每日铲除结团，两周整体换砂。',32.00,150,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/7f60ccad-55de-4fcf-be03-352cf97f315a.png',8,8,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(165,'草莓味豆腐猫砂','草莓味豆腐猫砂，果香覆盖清新持久。\n· 草莓香型偏淡，主要是压住氨味而不是抢戏\n· 豆腐砂结团快，可少量冲厕\n· 粉尘低，猫爪带出少\n适用：全阶段猫咪｜规格：6L/袋\n提示：铺 5-7cm，每日铲除结团，两周整体换砂。',39.00,170,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/7f60ccad-55de-4fcf-be03-352cf97f315a.png',8,14,1,0,'2026-10-14 21:07:01','2026-11-14 15:46:12'),(166,'逗猫棒','经典逗猫棒，羽毛加铃铛的基础款。\n· 杆身有弹性，甩起来轨迹像猎物，猫更爱扑\n· 铃铛声配合羽毛晃动，注意力一下就抓住\n· 便宜耐造，坏了换一根不心疼\n适用：全阶段猫咪｜规格：长约 50cm\n提示：玩耍时请在旁陪同，破损后立即停止使用。',20.00,60,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/13ac8cfc-1f0e-4ebc-be8d-827aed8dfc97.png',3,2,1,0,'2026-10-16 20:17:56','2026-11-14 15:46:12'),(167,'狗狗抱枕（卡提西亚联名款）','狗狗造型抱枕，联名款，人宠共用。\n· 短绒面料，抱起来手感软，狗靠着也舒服\n· 填充饱满不塌，用了几个月还是鼓的\n· 外套可拆洗，狗毛和口水都好处理\n适用：人用 / 狗靠枕｜规格：约 45cm\n提示：建议定期水洗或擦拭，阴干避免暴晒。',100.00,100,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/56a5eef5-ca6d-4fc3-bc74-3b00409abf20.png',2,2,1,0,'2026-10-16 21:23:39','2026-11-14 15:46:12'),(168,'猫猫抱枕（卡提西亚联名款）','猫咪造型抱枕，联名款，沙发摆件兼靠垫。\n· 立体猫脸造型，摆在沙发上有装饰感\n· 短绒面料亲肤，猫自己也愿意趴\n· 外套可拆洗，日常打理方便\n适用：人用 / 猫靠枕｜规格：约 45cm\n提示：建议定期水洗或擦拭，阴干避免暴晒。',80.00,100,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/b2b1de48-8ff5-4bf4-bde9-4b9139189834.png',2,2,1,0,'2026-10-16 21:27:19','2026-11-14 15:46:12'),(169,'洛瑟拉抱枕（大型犬用）','大型犬用超大抱枕，体型大的狗也能整只靠上。\n· 尺寸加大，金毛、阿拉斯加趴上去不显局促\n· 高回弹填充，压久了也能回弹\n· 面料耐抓耐磨，爪子刨几下不起球\n适用：大型犬 / 人用靠垫｜规格：约 70cm\n提示：建议定期水洗或擦拭，阴干避免暴晒。',200.00,100,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/e03f2716-21d8-4e91-b626-59606bbbe308.png',2,2,1,0,'2026-10-16 21:39:33','2026-11-14 15:46:12'),(170,'清宵的袜子','宠物小袜子，防滑保暖兼拍照道具。\n· 底部带防滑点，室内跑动不打滑\n· 柔软面料，冬天防冰面冻爪\n· 造型可爱，拍宠物照片时很出片\n适用：小型犬 / 猫咪｜规格：4 只/套\n提示：首次使用先短时间试穿，观察是否排斥。',100.00,98,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/d786cd33-80e3-47c9-8b13-bbde18726be1.png',3,2,1,3,'2026-11-14 10:05:40','2026-11-15 14:58:49'),(171,'洛瑟拉的袜子','校长洛瑟拉穿了两个星期的袜子',200.00,8,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/cb7577b4-b71e-45a4-bc75-a8a7bf2c48ff.png',3,2,1,3,'2026-11-14 18:00:30','2026-11-15 12:57:30'),(172,'清宵师尊的指导','下单即可预约清宵师尊的指导',99600.00,19,'https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/upload/7ffe2a05-b2ab-4b09-8a24-78aca9b6060c.png',2,2,1,24,'2026-11-15 15:02:03','2026-11-15 15:39:16');
/*!40000 ALTER TABLE `product` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `recharge_record`
--

DROP TABLE IF EXISTS `recharge_record`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `recharge_record` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `user_id` bigint NOT NULL COMMENT '用户ID',
  `recharge_no` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '充值单号',
  `amount` decimal(10,2) NOT NULL COMMENT '充值金额',
  `payment_method` int DEFAULT '1' COMMENT '支付方式：1-支付宝 2-微信 3-银行卡',
  `status` tinyint NOT NULL DEFAULT '0' COMMENT '状态 0-待支付 1-已到账 3-异常已退款',
  `trade_no` varchar(64) DEFAULT NULL COMMENT '支付宝交易号（幂等+对账）',
  `pay_time` datetime DEFAULT NULL COMMENT '支付时间',
  `notify_time` datetime DEFAULT NULL COMMENT '回调到达时间',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`) USING BTREE,
  UNIQUE KEY `recharge_no` (`recharge_no`) USING BTREE,
  UNIQUE KEY `uk_trade_no` (`trade_no`),
  KEY `idx_user_id` (`user_id`) USING BTREE,
  KEY `idx_recharge_no` (`recharge_no`) USING BTREE
) ENGINE=InnoDB AUTO_INCREMENT=29 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci ROW_FORMAT=DYNAMIC COMMENT='充值记录表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `recharge_record`
--

LOCK TABLES `recharge_record` WRITE;
/*!40000 ALTER TABLE `recharge_record` DISABLE KEYS */;
INSERT INTO `recharge_record` (`id`, `user_id`, `recharge_no`, `amount`, `payment_method`, `status`, `create_time`) VALUES (1,1,'RC177007865651120F6',1.00,1,1,'2026-02-03 08:30:57'),(2,1,'RC1770078663664AED8',50.00,1,1,'2026-02-03 08:31:04'),(3,7,'RC1770195071377B9D6',1.00,1,1,'2026-02-04 16:51:11'),(4,7,'RC177019508786503E5',34.00,1,1,'2026-02-04 16:51:28'),(5,7,'RC1770195095868EFB2',34.00,1,1,'2026-02-04 16:51:36'),(6,7,'RC17701951147284DFF',500.00,1,1,'2026-02-04 16:51:55'),(7,7,'RC177226620934303CD',1000.00,1,1,'2026-02-28 16:10:09'),(8,7,'RC17727113956620CF7',1000.00,1,1,'2026-03-05 19:49:56'),(9,7,'RC177271573288359bae758',1.00,1,1,'2026-03-05 21:02:13'),(10,7,'RC177271584752663c7da6d',123.00,1,1,'2026-03-05 21:04:08'),(11,7,'RC1772715855433eb6d86e3',12.00,1,1,'2026-03-05 21:04:15'),(12,7,'RC177271677254142351646',1000.00,1,1,'2026-03-05 21:19:33'),(13,1,'RC17727815024245d5f45a7',10000.00,1,1,'2026-03-06 15:18:22'),(14,7,'RC1772784327969a3e6bfb3',5000.00,1,1,'2026-03-06 16:05:28'),(15,7,'RC177340997805838c7352b',1.00,1,1,'2026-03-13 21:52:58'),(16,7,'RC177426480310872dd0790',1000.00,1,1,'2026-03-23 19:20:03'),(17,7,'RC177478345450188a29c7a',1.00,2,1,'2026-03-29 19:24:15'),(18,10,'RC1776339002666b71fb2db',100.50,1,1,'2026-04-16 19:30:03'),(19,7,'RC1776345847344e847e0e0',1.00,2,1,'2026-04-16 21:24:07'),(20,12,'RC177640848293781ff9750',50.00,1,1,'2026-04-17 14:48:03'),(24,12,'RC1776409341542d179c2f0',500.00,1,1,'2026-04-17 15:02:22'),(25,12,'RC1776414542643c923da2d',100.00,1,1,'2026-04-17 16:29:03'),(26,7,'RC1779189344605b9256eff',1.00,2,1,'2026-05-19 19:15:45'),(27,7,'RC1779189651331a732395c',1.00,2,1,'2026-05-19 19:20:51'),(28,7,'RC1779189831961bb4a926f',1.00,2,1,'2026-05-19 19:23:52');
/*!40000 ALTER TABLE `recharge_record` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `review`
--

DROP TABLE IF EXISTS `review`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `review` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `order_id` bigint DEFAULT NULL COMMENT '订单ID',
  `product_id` bigint NOT NULL COMMENT '商品ID',
  `user_id` bigint NOT NULL COMMENT '用户ID',
  `rating` int DEFAULT NULL COMMENT '评分：1-5星',
  `content` text CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci COMMENT '评价内容',
  `images` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '评价图片',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP,
  `status` varchar(20) DEFAULT '0' COMMENT '0待审核 1通过 2拒绝',
  PRIMARY KEY (`id`) USING BTREE,
  UNIQUE KEY `uk_order_product` (`order_id`,`product_id`),
  KEY `idx_product_id` (`product_id`) USING BTREE,
  KEY `idx_order_id` (`order_id`) USING BTREE
) ENGINE=InnoDB AUTO_INCREMENT=161 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci ROW_FORMAT=DYNAMIC COMMENT='评价表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `review`
--

LOCK TABLES `review` WRITE;
/*!40000 ALTER TABLE `review` DISABLE KEYS */;
INSERT INTO `review` (`id`, `order_id`, `product_id`, `user_id`, `rating`, `content`, `images`, `create_time`, `status`) VALUES (1,5,5,1,5,'测试',NULL,'2026-02-03 08:38:10','1'),(2,7,4,7,5,'非常好用',NULL,'2026-02-04 16:54:21','1'),(3,8,3,7,5,'666666',NULL,'2026-02-04 21:32:57','1'),(5,9,37,7,5,'66666',NULL,'2026-02-28 16:11:54','1'),(6,9,32,7,5,'666666',NULL,'2026-02-28 16:12:02','1'),(9,10,39,7,5,'量大管饱。',NULL,'2026-03-05 22:18:42','1'),(10,11,37,7,5,'猫爱吃',NULL,'2026-03-06 15:16:39','1'),(11,12,42,7,5,'不粘连，好清理。',NULL,'2026-03-06 16:24:49','1'),(13,14,40,7,5,'917813',NULL,'2026-03-23 19:30:13','1'),(16,13,38,7,5,'测试',NULL,'2026-03-29 19:28:20','1'),(18,33,30,12,5,'测试',NULL,'2026-04-17 15:44:30','1'),(19,37,29,7,5,'测试',NULL,'2026-05-19 19:26:08','1'),(23,54,171,7,5,'使用体验很好！！！',NULL,'2026-11-14 21:53:23','1'),(25,55,1,1,4,'（测试）评价改造验证',NULL,'2026-11-14 22:01:08','1'),(27,37,24,7,4,'总体还可以，猫比较喜欢吃',NULL,'2026-11-14 22:11:27','1'),(28,61,171,7,5,'使用体验非常好，就是不耐用，这已经是第二次购买',NULL,'2026-11-15 13:00:40','1'),(29,62,170,7,5,'味道真足，用完了还会加量购买',NULL,'2026-11-15 13:03:47','1'),(30,63,170,7,5,'又买了，太令人上头，根本停不下来',NULL,'2026-11-15 13:07:14','1'),(37,NULL,1,17,5,'金毛吃了两个月，毛比以前亮，便便也成型，10kg 一大袋能吃一个多月。',NULL,'2026-11-07 13:18:32','1'),(38,NULL,1,18,5,'颗粒偏大，正好适合我家拉布拉多，不至于一口吞下去。',NULL,'2026-10-31 13:18:32','1'),(39,NULL,1,19,4,'适口性可以，就是袋子没有密封条，开封后得自己倒进密封桶。',NULL,'2026-10-24 13:18:32','1'),(40,NULL,1,20,3,'我家狗肠胃敏感，换这个有点软便，掺着旧粮吃才稳住。',NULL,'2026-10-17 13:18:32','1'),(41,NULL,1,21,5,'算下来比小包装便宜不少，多狗家庭建议囤大袋。',NULL,'2026-10-10 13:18:32','1'),(42,NULL,2,18,5,'挑食的三花都肯吃，颗粒小，老猫嚼着不费劲。',NULL,'2026-11-02 13:18:32','1'),(43,NULL,2,19,4,'配方不错，就是价格偏高，赶上活动才划算。',NULL,'2026-10-26 13:18:32','1'),(44,NULL,2,20,5,'吃了半年体重稳定，没出现过软便。',NULL,'2026-10-19 13:18:32','1'),(45,NULL,2,21,3,'味道比之前吃的国产粮淡，两只猫吃到一半就开始剩。',NULL,'2026-10-12 13:18:32','1'),(46,NULL,2,22,4,'袋口有拉链，南方回南天也没受潮。',NULL,'2026-10-05 13:18:32','1'),(47,NULL,4,20,5,'结团很快，铲起来是一整块不散，除臭也还行。',NULL,'2026-10-23 13:18:32','1'),(48,NULL,4,21,4,'粉尘比之前用的低，但倒砂时还是能看到一点白烟。',NULL,'2026-10-16 13:18:32','1'),(49,NULL,4,22,2,'猫刨得凶，带出特别多，厕所门口一天得扫三遍。',NULL,'2026-10-09 13:18:32','1'),(50,NULL,4,23,5,'脚感接近它习惯的沙子，换了之后没在外面乱尿。',NULL,'2026-10-02 13:18:32','1'),(51,NULL,4,16,4,'10L 装不算多，单猫两周左右就用完了。',NULL,'2026-09-25 13:18:32','1'),(52,NULL,20,20,5,'老牌子，猫吃了两年没换过，稳定不出事。',NULL,'2026-10-23 13:18:32','1'),(53,NULL,20,21,4,'适口性稳，就是颗粒有点油，碗底会留油印。',NULL,'2026-10-16 13:18:32','1'),(54,NULL,20,22,5,'家里三只都吃这个，不用分开喂，省心。',NULL,'2026-10-09 13:18:32','1'),(55,NULL,20,23,3,'最近涨价有点明显，同价位能挑到配方更好的。',NULL,'2026-10-02 13:18:32','1'),(56,NULL,20,16,4,'便便味道比以前小，铲屎没那么冲。',NULL,'2026-09-25 13:18:32','1'),(57,NULL,24,16,5,'汤汁多，我家猫不爱喝水，靠这个补水正好。',NULL,'2026-10-03 13:18:32','1'),(58,NULL,24,17,4,'肉块偏少，主要是汤，拌干粮刚好。',NULL,'2026-09-26 13:18:32','1'),(59,NULL,24,18,5,'一罐 85g 一次吃完不浪费，多猫家庭可以开两罐。',NULL,'2026-09-19 13:18:32','1'),(60,NULL,24,19,3,'收到有几罐边缘凹陷，不影响吃但观感一般。',NULL,'2026-09-12 13:18:32','1'),(61,NULL,24,20,4,'挑食猫愿意吃，比之前买的国产罐适口性好。',NULL,'2026-09-05 13:18:32','1'),(62,NULL,29,21,5,'高度够，猫能整个伸开抓，剑麻两天就被抓出毛边。',NULL,'2026-09-08 13:18:32','1'),(63,NULL,29,22,4,'底座有点轻，猫扑上去会晃，压了本书才稳当。',NULL,'2026-09-01 13:18:32','1'),(64,NULL,29,23,2,'我家猫完全不感兴趣，现在摆客厅当装饰了。',NULL,'2026-08-25 13:18:32','1'),(65,NULL,29,16,5,'比纸板抓板耐用，掉屑少，扫起来省事。',NULL,'2026-11-06 13:18:32','1'),(66,NULL,29,17,4,'造型好看不占地方，放沙发边正合适。',NULL,'2026-10-30 13:18:32','1'),(67,NULL,31,23,5,'水流声很小，晚上放卧室也不吵。',NULL,'2026-08-29 13:18:32','1'),(68,NULL,31,16,4,'猫确实喝得多了，但滤芯两周就得换，耗材有点费。',NULL,'2026-11-10 13:18:32','1'),(69,NULL,31,17,3,'拆洗麻烦，水泵缝隙里的毛不好清理。',NULL,'2026-11-03 13:18:32','1'),(70,NULL,31,18,5,'容量大，出门两天不用管。',NULL,'2026-10-27 13:18:32','1'),(71,NULL,31,19,4,'用了三个月没出故障，就是电源线偏短。',NULL,'2026-10-20 13:18:32','1'),(72,NULL,37,21,5,'美短吃了半年，肌肉量看着比以前结实，掉毛也少了些。',NULL,'2026-10-18 13:18:32','1'),(73,NULL,37,22,4,'颗粒大，逼着它慢慢嚼，吃完不会立刻吐出来。',NULL,'2026-10-11 13:18:32','1'),(74,NULL,37,23,3,'2kg 对两只猫来说太小，半个月见底，性价比一般。',NULL,'2026-10-04 13:18:32','1'),(75,NULL,37,16,5,'换毛季没怎么吐毛球，化毛效果能感觉到。',NULL,'2026-09-27 13:18:32','1'),(76,NULL,37,17,4,'适口性不错，就是开袋后味道散得比较快。',NULL,'2026-09-20 13:18:32','1'),(77,NULL,39,23,5,'换粮期掺着吃，一点没软便，救了我家玻璃胃。',NULL,'2026-10-08 13:18:32','1'),(78,NULL,39,16,4,'效果不错，但单喂有点贵，我是混着普通粮喂。',NULL,'2026-10-01 13:18:32','1'),(79,NULL,39,17,5,'之前一紧张就拉稀，吃这个之后稳定多了。',NULL,'2026-09-24 13:18:32','1'),(80,NULL,39,18,3,'颗粒偏小，大猫吃着费劲，会掉一地。',NULL,'2026-09-17 13:18:32','1'),(81,NULL,39,19,4,'益生菌味比较重，猫一开始不太接受。',NULL,'2026-09-10 13:18:32','1'),(82,NULL,44,20,5,'训练奖励很好用，狗听到袋子响就跑过来。',NULL,'2026-09-13 13:18:32','1'),(83,NULL,44,21,4,'碎末有点多，袋底一堆渣，拌粮吃掉不算浪费。',NULL,'2026-09-06 13:18:32','1'),(84,NULL,44,22,5,'猫狗都吃，成分干净，没有乱七八糟的添加。',NULL,'2026-08-30 13:18:32','1'),(85,NULL,44,23,3,'500g 看着大，其实冻干很轻，不太经吃。',NULL,'2026-11-11 13:18:32','1'),(86,NULL,44,16,5,'复水后肉味很足，挑食猫也肯吃。',NULL,'2026-11-04 13:18:32','1'),(87,NULL,50,18,5,'出粮准时，出差三天不用担心饿着。',NULL,'2026-11-02 13:18:32','1'),(88,NULL,50,19,3,'粮粒偏小会卡在出口，得手动拨一下。',NULL,'2026-10-26 13:18:32','1'),(89,NULL,50,20,4,'APP 设置简单，就是断网后要重新配一次。',NULL,'2026-10-19 13:18:32','1'),(90,NULL,50,21,5,'分餐控制得准，减肥期的猫按量喂很方便。',NULL,'2026-10-12 13:18:32','1'),(91,NULL,50,22,4,'储粮桶能整个拆下来洗，这点比之前那台好。',NULL,'2026-10-05 13:18:32','1'),(92,NULL,54,22,5,'吸水快，一片能顶一晚，垫子不返渗。',NULL,'2026-10-13 13:18:32','1'),(93,NULL,54,23,4,'尺寸偏小，中型犬用会漏到边上。',NULL,'2026-10-06 13:18:32','1'),(94,NULL,54,16,5,'50 片一包不占地方，价格也合适。',NULL,'2026-09-29 13:18:32','1'),(95,NULL,54,17,3,'有一两片边缘没压好，铺开是散的。',NULL,'2026-09-22 13:18:32','1'),(96,NULL,54,18,4,'除臭一般，尿完还是有点味道，得及时换。',NULL,'2026-09-15 13:18:32','1'),(97,NULL,58,18,5,'软的，砸到狗嘴也不疼，耐咬程度比预期好。',NULL,'2026-09-23 13:18:32','1'),(98,NULL,58,19,3,'太轻了，扔出去飞不远，风一大就飘。',NULL,'2026-09-16 13:18:32','1'),(99,NULL,58,20,5,'边牧玩了两周才咬出个口子，算耐用。',NULL,'2026-09-09 13:18:32','1'),(100,NULL,58,21,4,'能浮水，夏天带去河边正好。',NULL,'2026-09-02 13:18:32','1'),(101,NULL,58,22,4,'颜色亮，草地上一眼就能找到。',NULL,'2026-08-26 13:18:32','1'),(102,NULL,60,20,5,'一放地上猫就钻进去，来回冲了好几趟。',NULL,'2026-09-13 13:18:32','1'),(103,NULL,60,21,4,'折叠方便，就是塑料摩擦声有点响。',NULL,'2026-09-06 13:18:32','1'),(104,NULL,60,22,5,'收纳起来很薄，塞柜子缝里就行。',NULL,'2026-08-30 13:18:32','1'),(105,NULL,60,23,3,'材质偏薄，猫抓几下就有划痕。',NULL,'2026-11-11 13:18:32','1'),(106,NULL,60,16,4,'两头开口，猫喜欢在里面埋伏扑人脚。',NULL,'2026-11-04 13:18:32','1'),(107,NULL,64,16,5,'滴在后颈猫没什么反应，一周后跳蚤没了。',NULL,'2026-11-12 13:18:32','1'),(108,NULL,64,17,4,'气味有点冲，刚滴完猫一直甩头。',NULL,'2026-11-05 13:18:32','1'),(109,NULL,64,18,3,'滴口不好控制量，容易一次挤太多。',NULL,'2026-10-29 13:18:32','1'),(110,NULL,64,19,5,'三支装正好三个月，比去宠物医院便宜。',NULL,'2026-10-22 13:18:32','1'),(111,NULL,64,20,4,'滴完得戴脖圈，不然会蹭到沙发上。',NULL,'2026-10-15 13:18:32','1'),(112,NULL,66,18,5,'拉稀那两天拌在粮里，第二天就成型了。',NULL,'2026-11-02 13:18:32','1'),(113,NULL,66,19,4,'效果可以，就是粉末有点结块，不太好拌匀。',NULL,'2026-10-26 13:18:32','1'),(114,NULL,66,20,5,'换粮期提前吃，确实少了很多软便。',NULL,'2026-10-19 13:18:32','1'),(115,NULL,66,21,3,'我家狗闻出味道就不吃，只能混进罐头。',NULL,'2026-10-12 13:18:32','1'),(116,NULL,66,22,4,'一盒能吃挺久，开封后记得密封。',NULL,'2026-10-05 13:18:32','1'),(117,68,171,7,5,'用的太快了，还有库存较少，希望能多多补货，我要大量购买',NULL,'2026-11-15 13:30:45','1'),(120,78,172,7,5,'清宵师尊人好，她的服务令我和我的宠物都身心愉悦！',NULL,'2026-11-15 15:26:40','1'),(141,NULL,172,7,5,'肩颈硬得像石头，师傅一点点揉开，手法很稳，按完当晚睡得特别沉。',NULL,'2026-11-14 15:33:06','1'),(142,NULL,172,7,5,'认穴准，腰部劳损按完松了一大截，起身都不发沉了。',NULL,'2026-11-13 15:33:06','1'),(143,NULL,172,7,5,'力度会随时问，不会闷头按，按完肩背是热的不是疼的。',NULL,'2026-11-12 15:33:06','1'),(144,NULL,172,7,5,'做的是养生调理，师傅顺手讲了几个平时坐姿和拉伸的要点，很实用。',NULL,'2026-11-11 15:33:06','1'),(145,NULL,172,7,5,'第二次来了，这次重点按腰，做完走路轻快不少。',NULL,'2026-11-10 15:33:06','1'),(146,NULL,172,7,5,'手法是正经学过的那种，不是随便揉揉，酸痛点在哪儿一按就中。',NULL,'2026-11-09 15:33:06','1'),(147,NULL,172,7,5,'环境安静，房间温度合适，趴着按完差点睡着。',NULL,'2026-11-08 15:33:06','1'),(149,NULL,172,7,4,'整体舒服，力度对我偏轻，说了加力之后好很多。',NULL,'2026-11-06 15:33:06','1'),(150,NULL,172,7,4,'腰椎老毛病，按完确实缓解，但两三天后又会回来，得长期做。',NULL,'2026-11-05 15:33:06','1'),(151,NULL,172,7,4,'性价比可以，时长足，就是店里等位的地方有点挤。',NULL,'2026-11-04 15:33:06','1'),(152,NULL,172,7,4,'师傅挺专业，会先问哪里不舒服再上手，不会一套流程走到底。',NULL,'2026-11-03 15:33:06','1'),(153,NULL,172,7,3,'手法没问题，但房间里能听到隔壁说话，安静度一般。',NULL,'2026-11-02 15:33:06','1'),(154,NULL,172,7,3,'按完当天挺舒服，第二天后背有点酸，说是正常反应。',NULL,'2026-11-01 15:33:06','1'),(155,NULL,172,7,3,'适合放松，想解决老毛病的话一次不太够。',NULL,'2026-10-31 15:33:06','1'),(156,NULL,172,7,3,'位置不太好找，楼里绕了两圈，体验打了点折扣。',NULL,'2026-10-30 15:33:06','1'),(157,NULL,172,7,2,'力度没控制好，第二天后背有一块淤青，反馈后态度还行但体验不好。',NULL,'2026-10-29 15:33:06','1'),(158,NULL,172,7,2,'预约的时间等了快半小时，按的时候一直看表，感觉赶时间。',NULL,'2026-10-28 15:33:06','1'),(159,NULL,172,7,1,'进门就开始推荐办卡，正经按的时间不到一半，全程在推销。',NULL,'2026-10-27 15:33:06','2'),(160,NULL,172,7,1,'师傅一直在讲养生道理，手上动作敷衍，按完跟没按一样。',NULL,'2026-10-26 15:33:06','2');
/*!40000 ALTER TABLE `review` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `user`
--

DROP TABLE IF EXISTS `user`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `user` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `username` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '用户名',
  `password` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '密码',
  `email` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '邮箱',
  `phone` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '手机号',
  `real_name` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '真实姓名',
  `address` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '地址',
  `balance` decimal(10,2) DEFAULT '0.00' COMMENT '账户余额',
  `role` int DEFAULT '0' COMMENT '角色：0-普通用户 1-商家 2-管理员',
  `status` int DEFAULT '1' COMMENT '状态：0-禁用 1-启用',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`) USING BTREE,
  UNIQUE KEY `username` (`username`) USING BTREE,
  UNIQUE KEY `uk_phone` (`phone`),
  KEY `idx_username` (`username`) USING BTREE,
  KEY `idx_role` (`role`) USING BTREE
) ENGINE=InnoDB AUTO_INCREMENT=24 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci ROW_FORMAT=DYNAMIC COMMENT='用户表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `user`
--

LOCK TABLES `user` WRITE;
/*!40000 ALTER TABLE `user` DISABLE KEYS */;
INSERT INTO `user` (`id`, `username`, `password`, `email`, `phone`, `real_name`, `address`, `balance`, `role`, `status`, `create_time`, `update_time`) VALUES (1,'admin','0192023a7bbd73250516f069df18b500','admin@petmall.com',NULL,NULL,NULL,9403.00,2,1,'2026-01-18 14:06:21','2026-11-15 14:40:01'),(2,'merchant1','e10adc3949ba59abbe56e057f20f883e','merchant1@petmall.com',NULL,NULL,NULL,0.00,1,1,'2026-01-18 14:06:21','2026-02-04 17:15:20'),(3,'123456','e10adc3949ba59abbe56e057f20f883e','3512314@qq.com','13783177750',NULL,NULL,0.00,0,1,'2026-01-18 14:23:17','2026-01-18 14:23:16'),(4,'789789','21b95a0f90138767b0fd324e6be3457b','123456789@qq.com','17983799851',NULL,NULL,0.00,0,1,'2026-01-18 15:32:28','2026-01-18 15:32:28'),(5,'111111','e10adc3949ba59abbe56e057f20f883e','32431@qq.com','15270722801',NULL,NULL,0.00,0,1,'2026-01-18 22:15:44','2026-01-18 22:15:43'),(6,'121212','e10adc3949ba59abbe56e057f20f883e','3544217987@qq.com','17837988771',NULL,NULL,0.00,1,1,'2026-01-18 22:19:20','2026-02-06 13:44:24'),(7,'赵四','e10adc3949ba59abbe56e057f20f883e','3133239817@qq.com','15436755478',NULL,NULL,6464.30,0,1,'2026-02-04 16:50:06','2026-11-14 21:52:35'),(8,'海薇玛夫人','e10adc3949ba59abbe56e057f20f883e','3144523165@qq.com','13287453548',NULL,NULL,0.00,1,1,'2026-02-06 13:45:42','2026-04-10 20:09:25'),(12,'test001','e10adc3949ba59abbe56e057f20f883e','123456789@163.com','13800000000',NULL,NULL,115.40,0,1,'2026-04-17 12:36:09','2026-10-16 15:22:49'),(14,'merchant2','d964173dc44da83eeafa3aebbee9a1a0','3133239816@qq.com','13900000000',NULL,NULL,0.00,1,1,'2026-04-17 16:48:34','2026-05-19 19:25:09'),(15,'testuser','e10adc3949ba59abbe56e057f20f883e','18790416261@163.com','18790426161',NULL,NULL,0.00,0,1,'2026-05-19 19:34:43','2026-06-07 13:41:20'),(16,'豆豆妈','e39b11c785532c3dfd8a632142eabd6d',NULL,NULL,NULL,NULL,0.00,0,1,'2026-11-15 13:18:32','2026-11-15 13:18:32'),(17,'橘座大人','e39b11c785532c3dfd8a632142eabd6d',NULL,NULL,NULL,NULL,0.00,0,1,'2026-11-15 13:18:32','2026-11-15 13:18:32'),(18,'铲屎官老张','e39b11c785532c3dfd8a632142eabd6d',NULL,NULL,NULL,NULL,0.00,0,1,'2026-11-15 13:18:32','2026-11-15 13:18:32'),(19,'一只小柴','e39b11c785532c3dfd8a632142eabd6d',NULL,NULL,NULL,NULL,0.00,0,1,'2026-11-15 13:18:32','2026-11-15 13:18:32'),(20,'布偶麻麻','e39b11c785532c3dfd8a632142eabd6d',NULL,NULL,NULL,NULL,0.00,0,1,'2026-11-15 13:18:32','2026-11-15 13:18:32'),(21,'阿福他姐','e39b11c785532c3dfd8a632142eabd6d',NULL,NULL,NULL,NULL,0.00,0,1,'2026-11-15 13:18:32','2026-11-15 13:18:32'),(22,'遛狗不牵绳可耻','e39b11c785532c3dfd8a632142eabd6d',NULL,NULL,NULL,NULL,0.00,0,1,'2026-11-15 13:18:32','2026-11-15 13:18:32'),(23,'猫毛满天飞','e39b11c785532c3dfd8a632142eabd6d',NULL,NULL,NULL,NULL,0.00,0,1,'2026-11-15 13:18:32','2026-11-15 13:18:32');
/*!40000 ALTER TABLE `user` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `user_address`
--

DROP TABLE IF EXISTS `user_address`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `user_address` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `user_id` bigint NOT NULL,
  `receiver_name` varchar(50) NOT NULL,
  `receiver_phone` varchar(20) NOT NULL,
  `detail` varchar(255) NOT NULL,
  `is_default` tinyint DEFAULT '0',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_user_id` (`user_id`)
) ENGINE=InnoDB AUTO_INCREMENT=4 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `user_address`
--

LOCK TABLES `user_address` WRITE;
/*!40000 ALTER TABLE `user_address` DISABLE KEYS */;
INSERT INTO `user_address` (`id`, `user_id`, `receiver_name`, `receiver_phone`, `detail`, `is_default`, `create_time`, `update_time`) VALUES (3,7,'赵四','12890008000','上海市赵家村',1,'2026-11-14 15:46:00','2026-11-14 15:46:00');
/*!40000 ALTER TABLE `user_address` ENABLE KEYS */;
UNLOCK TABLES;
/*!40103 SET TIME_ZONE=@OLD_TIME_ZONE */;

/*!40101 SET SQL_MODE=@OLD_SQL_MODE */;
/*!40014 SET FOREIGN_KEY_CHECKS=@OLD_FOREIGN_KEY_CHECKS */;
/*!40014 SET UNIQUE_CHECKS=@OLD_UNIQUE_CHECKS */;
/*!40101 SET CHARACTER_SET_CLIENT=@OLD_CHARACTER_SET_CLIENT */;
/*!40101 SET CHARACTER_SET_RESULTS=@OLD_CHARACTER_SET_RESULTS */;
/*!40101 SET COLLATION_CONNECTION=@OLD_COLLATION_CONNECTION */;
/*!40111 SET SQL_NOTES=@OLD_SQL_NOTES */;

-- Dump completed on 2026-11-18 18:02:19

-- ── 物流模块（docs/trade/logistics-v1.md）──────────────────────────────
CREATE TABLE IF NOT EXISTS `logistics_record` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `order_id` bigint NOT NULL COMMENT '订单ID（一单一运单）',
  `company_code` varchar(16) NOT NULL COMMENT '物流公司编码 SF/ZTO/YTO/YD/JD/EMS/POST',
  `company_name` varchar(32) NOT NULL COMMENT '物流公司名称',
  `tracking_no` varchar(50) NOT NULL COMMENT '物流单号',
  `status` int NOT NULL DEFAULT 0 COMMENT '0在途 1已签收',
  `est_delivery` datetime DEFAULT NULL COMMENT '预计送达时间',
  `created_at` datetime DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_order_id` (`order_id`),
  UNIQUE KEY `uk_tracking_no` (`tracking_no`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='物流运单表';

CREATE TABLE IF NOT EXISTS `logistics_trace` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `record_id` bigint NOT NULL COMMENT '运单ID',
  `seq` int NOT NULL COMMENT '节点序号 0揽收…4签收',
  `node_time` datetime NOT NULL COMMENT '节点发生时间（计划时预填）',
  `location` varchar(100) DEFAULT NULL COMMENT '地点',
  `description` varchar(200) NOT NULL COMMENT '轨迹描述',
  `status` int NOT NULL DEFAULT 0 COMMENT '0待发生 1已发生',
  PRIMARY KEY (`id`),
  KEY `idx_record_seq` (`record_id`, `seq`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='物流轨迹明细表';

-- ── 高频查询索引（docs/perf/sql-tuning.md 的 EXPLAIN 结论）──────
-- 商品列表：WHERE status=? ORDER BY create_time DESC → 消除全表扫描和 filesort
ALTER TABLE product ADD INDEX idx_status_create (status, create_time, id);
-- 评价分页：WHERE product_id=? AND status=1 ORDER BY create_time DESC → 消除 filesort
ALTER TABLE review ADD INDEX idx_product_status_time (product_id, status, create_time);
-- 支付定时查单：WHERE payment_method=? AND status=0 AND create_time>=? ORDER BY create_time
ALTER TABLE payment ADD INDEX idx_method_status_time (payment_method, status, create_time);
