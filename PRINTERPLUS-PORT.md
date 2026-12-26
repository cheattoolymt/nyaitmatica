# Printer+ と Baritone の統合

- 基準は Nyaitmatica 0.20 の `eb57df375005d1e11e32a2e24bfb37daba80e091`。移植元は Kirisame 0.54 の `e74a87a6f38fc2bf0b23572cc66ed82711719c77`。
- `fi.dy.masa.litematica.printerplus` は分析、施工順序、補給、地上移動、ジョブ保存、既存Printerの予約と結果照合を持つ。既存の通常Printerは同じホットキーと設置経路を使う。材料箱の操作は登録済みのチェストとシュルカーボックスを使う。
- ModuleConflict、KirisameのHUD・チャット処理、ポリシー画面、独自イベント基盤への接続を除去した。Forgeのライフサイクル、Baritoneのワールド／送信イベント、クライアントが受信処理を終えた時点のMixinを使用する。補給はバニラのウィンドウ操作とサーバーの確認応答を使う。
- Kirisame側で修正された、変換済み設計図配置の復元、JSON保存、MaLiLibのキー解放処理を引き継いだ。Litematicaのリソース、MaLiLib、既存MOD IDを保持した。
- `vendor/baritone` は移植元のBaritone v1.2.19（Java版のElytra実装を含む）。NyaitmaticaのCoreModが3つのMixin設定を登録し、共有refmapで再難読化する。Schematica APIスタブはコンパイル専用。既定チャット接頭辞は `#`。
- 設定とジョブは `config/nyaitmatica/` に保存する。世界・配置・設計図の一致を確認して再開する。Kirisame固有の設定や保存済みジョブを自動移行する機能は含まない。

## ライセンスと再ビルド

Litematica、MaLiLib、Schematica／LunatriusCore由来のPrinter、翻訳とロゴの帰属は [PORTING.md](PORTING.md) を参照。既存ソースとヘッダーを保持する。Kirisame由来のPrinter+ソースおよびその翻訳はGPL-3.0。BaritoneはソースヘッダーのLGPL-3.0-or-laterに従い、上流のライセンスファイルを収録する。Mixin 0.7.11のライセンスもJARに含む。JDK 8で `bash gradlew clean build` を実行すると、同梱コンポーネントをソースから再ビルドして単一JARに再結合できる。
