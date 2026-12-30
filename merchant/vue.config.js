module.exports = {
  devServer: {
    // 商城 8081 / AI 8082 / 管理后台 8083，商家端用 8084
    port: 8084,
    // history 路由刷新时必须把所有非接口路径回落到 index.html，否则深链接 404
    historyApiFallback: true,
    proxy: {
      // 商家端只调业务接口，不需要 /ai（AI 用量看板是管理员的功能）
      '/api': {
        target: 'http://localhost:8080',
        changeOrigin: true
      }
    }
  }
}
