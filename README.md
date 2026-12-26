# Nyaitmatica 0.30（Minecraft 1.12.2）

Nyaitmatica は、Litematica の Minecraft Forge 1.12.2 向けブランチに Schematica の Printer を組み込んだ非公式クライアント MOD です。設計図を配置し、手持ちの建材を使って選択した配置を施工できます。

[GitHub Releases からダウンロード](https://github.com/cheattoolymt/nyaitmatica/releases/latest)

## 導入

| 必要なもの | バージョン・ファイル |
| --- | --- |
| Minecraft Java Edition | 1.12.2 |
| Minecraft Forge | 14.23.5.2860 |
| Java | Java 8 |
| Nyaitmatica | `nyaitmatica-1.12.2-0.30.jar` |

1. Forge 1.12.2 のクライアントプロファイルを Java 8 で起動できるようにします。
2. Nyaitmatica の JAR を、そのプロファイルの `mods` フォルダーに入れます。互換版 MaLiLib と Baritone 1.2.19 は同じ JAR に含まれます。Nyaitmatica の内部 MOD ID は `litematica` です。既存の Litematica がある場合は、JAR を入れ替えてください。
3. サーバー側には追加の MOD は不要です。参加するサーバーのルールに従って使用してください。

### 旧版から更新する場合

`mods` 内の旧版 Nyaitmatica JAR を `nyaitmatica-1.12.2-0.30.jar` に入れ替えます。別途導入した MaLiLib と Baritone の JAR も、このプロファイルから取り除いてください。

## Printer の使い方

1. `M` で Nyaitmatica メニューを開き、設計図を読み込んで配置します。「設計図の配置」で施工対象を選択します。
2. 設定の「ホットキー」で「プリンターの切り替え」に空いているキーを割り当てます。初期状態ではキーが未割り当てで、施工は停止しています。
3. 建材をインベントリに入れ、対象の近くでホットキーを押します。同じキーで停止できます。「プリンター」タブでは設置間隔、距離、ホットバーなどを設定できます。
4. 施工範囲は「描画レイヤー」で指定できます。全体描画を切っても、選択した有効な配置は施工対象になります。配置を解除したりワールドを離れたりすると施工を停止します。

砂・砂利・コンクリートパウダーなどは、真下の支えを実ワールドで確認してから設置します。

マップアートの読み込みには既存の Litematica の読み込み機能を使います。Minecraft 1.12.2 で使えるブロック ID とメタデータを含む設計図を使用してください。

## Printer+ の使い方

1. `M` から設計図を読み込み、有効な配置を選択します。設定の「プリンター」タブで通常Printerを有効にし、稼働中の通常Printerは停止します。
2. `M` → **Printer+** → **Supply regions** で、自分の資材箱を囲む始点と終点を指定します。対象ディメンションで有効にして **Apply** を押します。ラージチェストは両側を登録してください。
3. **Options** で施工方式や保護スロットを選択し、**Job** → **START** を押します。手持ちの材料と登録箱を使用し、Baritoneで地上を移動します。**Materials** で解析済みの必要材料を確認できます。
4. **PAUSE** / **RESUME** / **STOP** で制御できます。再起動後は同じワールドと配置で **LOAD JOB** → **RESUME** を使用します。Minecraftの操作設定にPrinter+のメニューと一時停止／再開のキーがあります。初期状態は未割り当てです。

Printer+のデータは `config/nyaitmatica/` に保存されます。通常Printerの設定と保存済みの設計図・配置は従来と同じです。Baritoneのコマンドは既定で `#help` から確認できます。

## ビルド

JDK 8 でソース ZIP を展開し、ルートで次のコマンドを実行します。Gradle Wrapper が Gradle 4.9 を取得します。初回は Forge、MCP マッピング、Minecraft ライブラリの取得にネットワーク接続が必要です。

```sh
./gradlew :build
```

Windows では `gradlew.bat :build` を実行します。

- Nyaitmatica は `build/libs/nyaitmatica-1.12.2-0.30.jar` に生成されます。
- ForgeGradle 3.0.197、Forge 14.23.5.2860、MCP stable 39 を使用します。生成された JAR は再難読化済みです。

移植元、ライセンス、変更理由、既知の制約は [PORTING.md](PORTING.md)、検証内容は [TEST-RESULTS.md](TEST-RESULTS.md) を参照してください。

## English quick start

Install Minecraft Java Edition 1.12.2, Forge 14.23.5.2860 and Java 8. Put the Nyaitmatica JAR in the client's `mods` folder. The same JAR includes MaLiLib and Baritone 1.2.19. Remove any separate copies of these dependencies from this profile. Nyaitmatica occupies the `litematica` mod ID, so remove any existing Litematica JAR first.

Open the Nyaitmatica menu with `M`. Load a schematic and select its enabled placement. In the Hotkeys tab, assign a key to **Toggle Printer**. Carry the required materials and press the key near the placement. The Printer and Render Layers tabs control the original placement settings and the active layer range. The dedicated server needs no Nyaitmatica installation.

For Printer+, select a placement, register your supply containers under **Supply regions**, choose the construction options, and press **START**. Pause and resume from the job screen or assign the Printer+ keys in Minecraft’s Controls.

Build the JAR with JDK 8 using `./gradlew :build` or `gradlew.bat :build` on Windows.
