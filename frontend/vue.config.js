module.exports = {
  devServer: {
    port: 8081,
    proxy: {
      // ponytail: 本版 http-proxy-middleware 按「路径包含」匹配，不是前缀匹配：
      // 键写 '/ai/'（带尾斜杠），只匹配 /ai/api/... 接口；写 '/ai' 会误伤含 "/ai" 的页面路由
      // 图片统一走 OSS 完整 URL，本机已无 /upload 代理（2026-12-29 统一）
      '/ai/': {
        target: 'http://localhost:8082',
        changeOrigin: true,
        pathRewrite: { '^/ai': '' }
      },
      '/api': {
        target: 'http://localhost:8080',
        changeOrigin: true
      }
    }
  }
}



