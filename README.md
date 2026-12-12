# Nyaitmatica 0.11（Minecraft 1.12.2）

Nyaitmatica は、Litematica の Minecraft Forge 1.12.2 向けブランチに Schematica の Printer を組み込んだ非公式クライアント MOD です。設計図を配置し、手持ちの建材を使って選択した配置を施工できます。

[GitHub Releases からダウンロード](https://github.com/cheattoolymt/nyaitmatica/releases/latest)

## 導入

| 必要なもの | バージョン・ファイル |
| --- | --- |
| Minecraft Java Edition | 1.12.2 |
| Minecraft Forge | 14.23.5.2860 |
| Java | Java 8 |
| Nyaitmatica | `nyaitmatica-1.12.2-0.11.jar` |
| MaLiLib | 同梱の `malilib-forge-1.12.2-0.10.0-dev.23.jar` |

1. Forge 1.12.2 のクライアントプロファイルを Java 8 で起動できるようにします。
2. 配布 ZIP 内の JAR 2本を、そのプロファイルの `mods` フォルダーに入れます。既に Litematica や別の版の MaLiLib がある場合は、該当する JAR を入れ替えてください。Nyaitmatica の内部 MOD ID は `litematica` です。
3. サーバー側には追加の MOD は不要です。参加するサーバーのルールに従って使用してください。

### 0.1.0・0.1.1 から更新する場合

`mods` 内の旧版 Nyaitmatica JAR を `nyaitmatica-1.12.2-0.11.jar` に入れ替えます。0.11 には 0.1.1 の Baritone・Seppuku 起動互換性修正が含まれます。配布済みの MaLiLib は引き続き使用できます。

## Printer の使い方

1. `M` で Nyaitmatica メニューを開き、設計図を読み込んで配置します。「設計図の配置」で施工対象を選択します。
2. 設定の「ホットキー」で「プリンターの切り替え」に空いているキーを割り当てます。初期状態ではキーが未割り当てで、施工は停止しています。
3. 建材をインベントリに入れ、対象の近くでホットキーを押します。同じキーで停止できます。「プリンター」タブでは設置間隔、距離、ホットバーなどを設定できます。
4. 施工範囲は「描画レイヤー」で指定できます。全体描画を切っても、選択した有効な配置は施工対象になります。配置を解除したりワールドを離れたりすると施工を停止します。

マップアートの読み込みには既存の Litematica の読み込み機能を使います。Minecraft 1.12.2 で使えるブロック ID とメタデータを含む設計図を使用してください。

## ビルド

JDK 8 でソース ZIP を展開し、ルートで次のコマンドを実行します。Gradle Wrapper が Gradle 4.9 を取得します。初回は Forge、MCP マッピング、Minecraft ライブラリ、Mixin の取得にネットワーク接続が必要です。

```sh
./gradlew :build :malilib:build
```

Windows では `gradlew.bat :build :malilib:build` を実行します。

- Nyaitmatica は `build/libs/nyaitmatica-1.12.2-0.11.jar` に生成されます。
- MaLiLib は `dependencies/malilib/build/libs/malilib-forge-1.12.2-0.10.0-dev.23.jar` に生成されます。
- ForgeGradle 3.0.197、Forge 14.23.5.2860、MCP stable 39 を使用します。両 JAR は再難読化済みです。

移植元、ライセンス、変更理由、既知の制約は [PORTING.md](PORTING.md)、検証内容は [TEST-RESULTS.md](TEST-RESULTS.md) を参照してください。

## English quick start

Install Minecraft Java Edition 1.12.2, Forge 14.23.5.2860 and Java 8. Put the two bundled JARs in the client's `mods` folder. Nyaitmatica occupies the `litematica` mod ID, so remove any existing Litematica JAR first.

Open the Nyaitmatica menu with `M`. Load a schematic and select its enabled placement. In the Hotkeys tab, assign a key to **Toggle Printer**. Carry the required materials and press the key near the placement. The Printer and Render Layers tabs control the original placement settings and the active layer range. The dedicated server needs no Nyaitmatica installation.

Build both jars with JDK 8 using `./gradlew :build :malilib:build` or `gradlew.bat :build :malilib:build` on Windows.
