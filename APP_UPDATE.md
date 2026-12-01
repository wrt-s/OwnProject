# App 发版 / OTA（布布大厨）

## 客户端检查接口（免登录）

- `GET /api/app/version`
- 回退：`GET /uploads/apk/version.json`

示例 JSON：

```json
{
  "versionCode": 11,
  "versionName": "1.1.0-bubu",
  "apkUrl": "http://47.102.84.75:81/uploads/apk/Love-1.1.0-bubu.apk",
  "forceUpdate": false,
  "changelog": "更新说明…",
  "sha256": ""
}
```

## 运维步骤（真机 OTA）

1. 把签名一致的 APK 放到服务器项目运行目录下的 `uploads/apk/`（例：`Love-1.1.0-bubu.apk`）。
2. 更新同目录 `version.json`（或改 `application.yml` 中 `love.app.*` 后重启）。优先读外部 `uploads/apk/version.json`，改文件即可，无需改代码。
3. 确认 `/uploads/**` 静态可访问、`/api/app/version` 免登录。
4. 部署新 jar 后**无需**本机启服务验证；线上重启后再用旧包点「检查更新」。

> 注意：`/api/app/device/register` 仍需登录，勿与 version 混用。
