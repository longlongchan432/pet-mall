module.exports = {
  devServer: {
    // 8082 已被 ai-service 占用，后台改走 8083，避免抢端口
    port: 8083,
    // history 路由刷新时必须把所有非接口路径回落到 index.html，
    // 否则 /admin/ai-usage 这种深链接会 404（Cannot GET）
    historyApiFallback: true,
    proxy: {
      // 顺序很关键：本版 http-proxy-middleware 按「路径包含」匹配，不是前缀匹配。
      // 1) 键写 '/ai/'（带尾斜杠）：只匹配 /ai/api/... 这类接口；写 '/ai' 会误伤后台路由
      //    /admin/ai-usage（含子串 "/ai"），刷新页面时被代理到 AI 服务返回 FastAPI 404。
      // 2) /ai/ 必须在 /api 前：/ai/api/usage 含 "/api"，放后面会被转发给 Tomcat 变 404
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



