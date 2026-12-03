module.exports = {
  devServer: {
    port: 8081,
    proxy: {
      // ponytail: 本版 http-proxy-middleware 按「路径包含」匹配，不是前缀匹配：
      // 1) 键写 '/ai/'（带尾斜杠），只匹配 /ai/api/... 接口；写 '/ai' 会误伤含 "/ai" 的页面路由
      // 2) '/ai/' 与 '/api' 都必须在 '/upload' 之前：/ai/api/... 含 /api、/api/file/upload 含 /upload
      '/ai/': {
        target: 'http://localhost:8082',
        changeOrigin: true,
        pathRewrite: { '^/ai': '' }
      },
      '/api': {
        target: 'http://localhost:8080',
        changeOrigin: true
      },
      // 图片地址：本地开发后端 local 存储直出在 /api/upload/**（WebConfig 映射挂在 context-path 下）；
      // 连 Ubuntu 文件服务器（sftp 模式，nginx 直出 /upload/）时设 UPLOAD_BASE=http://<服务器IP>
      '/upload': {
        target: process.env.UPLOAD_BASE || 'http://localhost:8080/api',
        changeOrigin: true
      }
    }
  }
}



