# 移植元と変更点

| コンポーネント | リポジトリと固定コミット | ライセンス |
| --- | --- | --- |
| Litematica | [maruohon/litematica • pre-rewrite/forge/1.12.2 • 25d51bc](https://github.com/maruohon/litematica/tree/25d51bc33d1a08394d23217bda261a417b82ff5c) | LGPL-3.0。作者 masa |
| Schematica Printer | [Lunatrius/Schematica • master • dfab015](https://github.com/Lunatrius/Schematica/tree/dfab015f8436d61f7a362052659eb5bfee9f4271) | MIT。Jadran “Lunatrius” Kotnik |
| 座標・走査補助 | [Lunatrius/LunatriusCore • master • 99b3846](https://github.com/Lunatrius/LunatriusCore/tree/99b3846181797bf69ff529ebef06f599b0de23da) | MIT。Jadran “Lunatrius” Kotnik |
| MaLiLib | [maruohon/malilib • pre-rewrite/forge/1.12.2 • 82fae82](https://github.com/maruohon/malilib/tree/82fae82205e6deae1f8aceb7c459a1287c2b30aa) | LGPL-3.0。作者 masa |
| 日本語の翻訳データ | [sakura-ryoko/litematica • a6de777](https://github.com/sakura-ryoko/litematica/tree/a6de777df1bbc984aa35709fc58dc312f5e36685) と [sakura-ryoko/malilib • d5db46d](https://github.com/sakura-ryoko/malilib/tree/d5db46de9e456577ef319e812b8bf6bcda267eb4) の `ja_jp.json` | LGPL-3.0。互換キーを採用し、1.12.2 向けの文言を追加・調整 |
| 過去の移植の参考資料 | [squeeglii/Litematica-1.12-Printer • forge_1.12.2 • 3438dff](https://github.com/squeeglii/Litematica-1.12-Printer/tree/3438dff9f40b322a616fa455669e02f25127f65b) | リポジトリに LGPL-3.0 文書。README は描画クラッシュと設定画面の未統合を記録 |

Litematica と MaLiLib のライセンス全文はそれぞれの `COPYING.txt` と `COPYING.LESSER.txt` にあります。抽出コードの MIT 著作権表示は `licenses/` と Nyaitmatica JAR に収録しています。Mixin と MaLiLib は Nyaitmatica JAR に同梱され、ライセンス文書も収録しています。Nyaitmatica の猫のロゴは依頼時に提供された PNG をそのまま使用しました。

## Printer 原本との差分

`printer-upstream.diff` は、Schematica と LunatriusCore の原本と、本プロジェクトに収録した対応クラスの差分です。

| 変更箇所 | 理由 |
| --- | --- |
| パッケージの分離、ログと設定の参照変更 | Schematica や LunatriusCore の MOD を依存関係として必要とせず、MaLiLib の設定を読み取れるようにするため |
| 選択した配置と走査範囲 | 選択中の配置を実座標で取得し、元の X → Z → Y 順で走査できるようにするため。現行レイヤーの軸・範囲を同じ座標系に変換 |
| 区域外の除外とタイムアウト格納 | 複数サブ領域の間の空間と未ロードチャンクを処理対象から外し、離れたサブ領域が作る巨大な外接箱のために配列を全確保しないようにするため。元コードと同様、対象位置を調べるときに残り回数を減算 |
| 設計図ワールドの参照 | Litematica の既存のチャンク配置処理でブロック状態とタイル NBT を展開。複数配置が重なっても選択した配置のデータだけを参照するため、Printer 用のワールドを使用 |
| プレイヤー位置の受け渡し | 描画の設定と独立した Forge イベントから元コードと同じ補間式で位置を取得。ワールド切り替え直後には現在位置を使用 |
| 落下ブロックの設置判定 | 実ワールドで真下の支えを確認し、Printer が置いた支えはサーバーのブロック更新を待ってから使うため |
| 再マッピング | 同じ方向を表すメソッドを、移植先の MCP stable 39 の名前で参照 |

設置判定、隣接面の選択、アイテムの選択と入れ替え、既存パケット、元の Tick カウンター式は抽出コードを使用しています。`Place Delay` の範囲は 0～20（初期値 1）、`Placement Distance` は 1～5（初期値 5）、`Timeout` は 0～100（初期値 10）です。ホットバーの初期設定は 6～9 番です。破壊は元の Printer と同じくクリエイティブ用です。

## 既知の制約

- **施工対象** — 選択中の有効な配置 1件です。別の配置を選択すると停止します。サブ領域は配置側の有効状態に従います。
- **読み込み** — 既存 Litematica が読み込める形式と Minecraft 1.12.2 のブロックに依存します。新しいバージョン用の MapartCraft 出力は形式とブロックの互換性を確認してください。
- **設置** — 足場、落下、向き、建材、リーチ、サーバー側の制限は Minecraft と移植元 Printer の挙動に従います。
- **翻訳** — Nyaitmatica と内蔵 MaLiLib の日本語リソースを収録しています。ログやコードに直接書かれた一部の文言は英語で表示されます。
- **併用** — MOD ID が共通なので Litematica と同じプロファイルに入れられません。他の MOD パックや手動飛行との組み合わせの検証範囲はテスト結果に記載しています。

同梱した MaLiLib は、Nyaitmatica の起動処理から初期化し、設定表示名と説明を Minecraft の言語に合わせます。設定の保存キーは既存の内部名を使います。

## 0.1.1 の起動互換性修正

Seppuku のクラス変換処理が Mixin のメタデータ調査中に実行されると、Baritone が対象とする `GuiScreen` が読み込まれることがありました。Nyaitmatica の起動処理で、`SeppukuClassTransformer` を Mixin のメタデータ調査の対象から事前に外しています。Forge の通常のクラス定義時には引き続き Seppuku の変換が適用されます。

## Nyaitmatica 0.30

Printer+とその日本語リソースはCheatToolYMTのKirisame 0.54（`e74a87a6f38fc2bf0b23572cc66ed82711719c77`）を移植したGPL-3.0コードです。Baritoneの著作権表示とLGPL-3.0-or-laterの使用条件は同梱の `META-INF/licenses/baritone/` とソースヘッダーにあります。再結合に必要なソースとビルド手順は対応するソースZIPの [PRINTERPLUS-PORT.md](PRINTERPLUS-PORT.md) と [README.md](README.md) に収録します。
