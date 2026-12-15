package io.linguaspace.translation

import java.security.MessageDigest

enum class Source(val title: String) {
    AUTO("自动识别"), EN("英语"), JA("日语"), KO("韩语")
}

data class Profile(
    val enabled: Boolean = true,
    val online: Boolean = false,
    val source: Source = Source.AUTO,
    val safe: Boolean = false
)

object TextPolicy {
    private val sensitive = Regex(
        """(?i)(https?[:/]|www\.|@|(?:\d[ -]?){4}|[A-Za-z0-9_-]{24,}|password|passcode|sign in|log in|verification|card number|payment|one[- ]time|token|secret|otp\b|验证码|密码|支付|账号|银行卡|パスワード|認証|支払|비밀번호|인증|결제)"""
    )
    private val formatting = Regex("""%(?:\d+\$)?[.0-9]*[a-zA-Z%]|\{[^{}]{1,48}\}|\d+|\n""")
    private val han = Regex("""[\u3400-\u9fff\uf900-\ufaff]""")
    private val kana = Regex("""[\u3040-\u30ff]""")
    private val korean = Regex("""[\uac00-\ud7af\u1100-\u11ff]""")
    private val latin = Regex("[a-zA-Z]")

    fun accepts(text: String): Boolean =
        text.length in 1..384 && text.any(Char::isLetter) &&
            !sensitive.containsMatchIn(text) && text.none { it == '<' || it == '>' ||
                (it.isISOControl() && it != '\n') }

    fun identify(text: String, choice: Source): Source? = when {
        !accepts(text) -> null
        kana.containsMatchIn(text) -> Source.JA
        korean.containsMatchIn(text) -> Source.KO
        han.containsMatchIn(text) -> if (choice == Source.JA) Source.JA else null
        latin.containsMatchIn(text) -> choice.takeUnless { it == Source.AUTO } ?: Source.EN
        else -> null
    }

    private fun tokens(s: String) = formatting.findAll(s).map { it.value }.toList()
    fun valid(original: String, translated: String): Boolean =
        translated.isNotBlank() && translated.length <= 512 && translated != original &&
            !translated.contains('<') && !translated.contains('>') &&
            tokens(original) == tokens(translated) && translated.none { it.isISOControl() && it != '\n' }

    fun digest(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray()).joinToString("") { "%02x".format(it) }
}

object LocalDictionary {
    private val words = buildMap {
        val rows = """
New Game|ニューゲーム|はじめから|最初から|新游戏
Load|ロード|続きから|读取存档
Config|コンフィグ|環境設定|システム設定|设置
Gallery|ギャラリー|画廊
Exit|終了|ゲーム終了|退出
タイトルへ戻る|タイトルに戻る|返回标题
ゲームを終了しますか？|要退出游戏吗？
ゲームを終了しますか?|要退出游戏吗？
タイトルに戻りますか？|要返回标题画面吗？
よろしいですか？|确定吗？
セーブ|保存进度
データなし|データがありません|暂无存档
スキップ|Skip|跳过
オート|Auto|自动
メッセージ速度|文字表示速度|文字速度
音量|音量設定|音量设置
ボイス|语音
デフォルト|默认
初期化|恢复默认
閉じる|关闭
戻る|返回
Home|ホーム|홈|首页
Welcome|ようこそ|환영합니다|欢迎
Settings|設定|설정|设置
Network settings|ネットワーク設定|네트워크 설정|网络设置
Save|保存|저장|保存
Saved|保存しました|저장됨|已保存
Open|開く|열기|打开
Close|閉じる|닫기|关闭
Refresh|更新|새로고침|刷新
Cancel|キャンセル|취소|取消
Next|次へ|다음|下一步
Back|戻る|뒤로|返回
Notifications|通知|알림|通知
Help|ヘルプ|도움말|帮助
Try again|再試行|다시 시도|重试
Account|アカウント|계정|账户
Search|検索|검색|搜索
OK|確認|확인|确定
Delete|削除|삭제|删除
Edit|編集|편집|编辑
Done|完了|완료|完成
Share|共有|공유|分享
Continue|続行|계속|继续
Add|追加|추가|添加
Remove|削除する|제거|移除
Copy|コピー|복사|复制
Paste|貼り付け|붙여넣기|粘贴
Select all|すべて選択|모두 선택|全选
History|履歴|기록|历史记录
Favorites|お気に入り|즐겨찾기|收藏
Profile|プロフィール|프로필|个人资料
About|このアプリについて|정보|关于
Language|言語|언어|语言
Privacy|プライバシー|개인정보|隐私
General|一般|일반|通用
Advanced|詳細設定|고급|高级设置
Display|表示|화면|显示
Dark mode|ダークモード|다크 모드|深色模式
Download|ダウンロード|다운로드|下载
Upload|アップロード|업로드|上传
More|もっと見る|더보기|更多
New|新規|새로 만들기|新建
Yes|はい|예|是
No|いいえ|아니요|否
Enable|有効にする|활성화|启用
Disable|無効にする|비활성화|停用
Retry|やり直す|재시도|重试
Loading…|読み込み中…|불러오는 중…|加载中…
Loading...|読み込み中...|로딩 중...|加载中…
No results|結果なし|결과 없음|无结果
Start|開始|시작|开始
Stop|停止|중지|停止
Play|再生|재생|播放
Pause|一時停止|일시중지|暂停
Reset|リセット|초기화|重置
Send|送信|보내기|发送
Messages|メッセージ|메시지|消息
Library|ライブラリ|라이브러리|资料库
""".trimIndent()
        for (row in rows.lines()) {
            val parts = row.split('|')
            for (word in parts.dropLast(1)) if (word != parts.last()) put(word.lowercase(), parts.last())
        }
    }
    fun lookup(text: String): String? = words[text.trim().lowercase()]
}

