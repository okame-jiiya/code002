# ローカルAI（試作）

Pixel 10 Pro 以上の Android スマホで、AI モデルを端末に保存して **通信なし** で会話するアプリの試作です。

- 推論: Google 公式の [LiteRT-LM](https://github.com/google-ai-edge/LiteRT-LM)（`litertlm-android` 0.19.1）
- 標準モデル: Gemma 4 E4B（約 3.7GB）。E2B・Gemma 3 1B・Qwen 2.5 1.5B も選べる
- モデル入替: おすすめ一覧からダウンロード / URL（.litertlm）から追加 / 端末内ファイルの取り込み
- GPU で読み込めないときは自動で CPU に切り替え
- 会話は端末内（`filesDir/chats`）に保存。履歴を開くと続きから話せる
- 思考モード（Gemma 4）、温度、扱える長さ、基本の指示を設定で変更
- 会話からの学習（記憶タブ）: 会話を切り替えたときや「覚える」で、AI が会話を読み返して
  プロフィール・話し方の好み・会話の要約を書き出す。候補は承認してから使う（自動承認も可）。
  次の会話では承認済みの記憶と、最初の質問に近い過去の要約（最大3件）を指示文に添える。
  応答の 👍👎 も好みを学ぶ手がかりにする。記憶は JSON で書き出し・読み込みできる
- 音声会話: 🎙 で日本語で話しかけ、返答を文ごとに読み上げる（Android の音声認識・TextToSpeech。
  端末内の日本語認識があればオフライン）。ハンズフリーなら話し終わると自動でまた聞き取る
- Google カレンダー: 端末に同期されたカレンダーを LiteRT-LM の道具呼び出しで確認・登録（Gemma 4）。
  登録は確認カードの「登録」（音声なら「はい」）で確定する。Google の API や OAuth は使わない

仕様書（実現性と構成、今後の段階）: https://claude.ai/artifact/Jn7r3Bg8N6j2zFWbpyBeDG

## インストール

[Release `local-ai-latest`](https://github.com/okame-jiiya/code002/releases/tag/local-ai-latest) の `LocalAi-debug.apk` をスマホで開いてインストールします（リポジトリが非公開のため GitHub へのログインが必要）。

## 構成

| 場所 | 役割 |
| --- | --- |
| `domain/` | モデル一覧、URL の解釈、履歴の切り詰め、記憶の抽出・統合・検索（Android に依存しない。単体テストあり） |
| `data/` | 設定・会話・記憶の保存、モデルのダウンロード（DownloadManager）と取り込み、カレンダー（`CalendarRepo`）、音声（`VoiceIO`） |
| `llm/` | LiteRT-LM の読み込み・会話・停止（`LlmEngine`）、カレンダーの道具（`CalendarTools`） |
| `ui/` | Compose の画面（チャット / モデル / 設定） |

## 次の段階

1. 専門知識パック（法律・会計税務から。EmbeddingGemma 2 で検索して出典つきで回答。記憶の検索も同じ仕組みに置き換える）
2. 画像・音楽生成、低解像度の GIF アニメ
