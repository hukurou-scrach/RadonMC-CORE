# RadonMC-CORE

Paper 1.21.x向けのオリジナル統合プラグインです。Vault / EssentialsX Economyを優先し、利用できない場合はSQLiteのフォールバック経済を使用します。

`/radon`または`/menu`でメインGUIを開きます。ゲーム内メッセージは英語に統一しています。

## 機能

- AFK / AFKゾーン / AFK報酬
- Amethyst残高
- Tools GUI
- オークション
- Billford請求
- Bounty
- Spawn / Warp設定
- Shop
- Home
- KEYALL
- Combatタグ
- 注文
- RTP
- アイテム売却
- Warp GUI
- チーム
- TPA GUI

## コマンド

主要コマンドは `/afk`, `/afkzone`, `/amethyst`, `/tools`, `/auction`, `/billford`, `/bounty`, `/setthings`, `/shop`, `/home`, `/keyall`, `/combat`, `/order`, `/rtp`, `/sell`, `/warpgui`, `/team`, `/tpa`, `/tpaccept`, `/tpadeny`です。

## ビルド

```bash
gradle clean build
```

ビルド成果物は `build/libs/RadonMC-CORE-1.2.3.jar`です。
