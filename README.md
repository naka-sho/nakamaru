# nakamaru 2.0

Rust と GTK 4、GtkSourceView 5 で作った日本語テキストエディタです。Ubuntu 24.04 x86-64 で動作確認しています。

## 起動

アプリ一覧で「nakamaru」を選ぶか、以下を実行します。複数のファイルを指定できます。

    ~/.local/share/nakamaru/nakamaru --show
    ~/.local/share/nakamaru/nakamaru --show README.md メモ.txt

常駐時はウィンドウの × で非表示、トレイの n またはアプリ一覧から再表示します。「ファイル → 終了」で完全に終了します。タブの × は文書を閉じます。未保存時は確認が出ます。ファイルマネージャーの「アプリで開く」にも対応します。

## 操作

| キー | 操作 |
| --- | --- |
| Ctrl+N / O / S | 新規作成 / 開く / 上書き保存 |
| Ctrl+Shift+S | 名前を付けて保存、文字コード・改行コードの変更 |
| Ctrl+W | タブを閉じる |
| Ctrl+PageUp / PageDown | 前 / 次のタブ |
| Ctrl+Z / Y | 元に戻す / やり直し |
| Ctrl+F / F3 / Shift+F3 | 検索 / 下候補 / 上候補 |
| Ctrl+H | 置換。選択範囲が一致すると「置換して次へ」で1件置換。一致しない場合は次を検索 |
| Ctrl+G | 指定行へ移動 |
| Ctrl+= / Ctrl+- / Ctrl+0 | 拡大 / 縮小 / 標準サイズ |
| Ctrl+Shift+M | Markdownプレビューの表示／非表示（ツールバーの「プレビュー」と同じ） |

正規表現は fancy-regex を使用します。置換では $1 で最初のキャプチャを参照できます。検索位置はタブ内で再利用し、編集すると破棄します。

## ファイルとプレビュー

新規は UTF-8 / LF です。UTF-8 と UTF-16LE/BE の BOM を認識し、BOM なしでは UTF-8、次に Windows-31J の順で判定します。EUC-JP は「開く」で指定できます。混在改行は保存時に統一します。変換できない文字のある場合は保存を中止します。外部変更の検知機能はありません。

.md / .markdown / .mdown / .mkd は右側にプレビューを開きます。プレビューの幅は境界をドラッグして調整できます。画像は代替テキスト、生の HTML は文字で表示します。外部リソースは取得しません。解析を別スレッドで行い、変更されたブロックを差し替えます。

## ビルドとインストール

実行には GTK 4.12 以上と GtkSourceView 5、トレイには StatusNotifierItem 対応のデスクトップが必要です。実行時に Rust のインストールは不要です。

ビルドには Rust 2024 対応の安定版 Cargo と、Ubuntu では通常 pkg-config、libgtk-4-dev、libgtksourceview-5-dev を使います。Ubuntu 24.04 x86-64 ではインストール済みの共有ライブラリからもビルドできます。

    ./build-rust.sh
    ./build-rust.sh test
    ./install-linux.sh

インストール先は ~/.local/share/nakamaru/ です。更新後は常駐アプリを終了して起動し直します。自動起動を解除するには ~/.config/autostart/nakamaru.desktop を削除します。パスは XDG の標準設定の場合です。
