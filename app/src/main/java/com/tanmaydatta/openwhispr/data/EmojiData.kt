package com.tanmaydatta.openwhispr.data

data class EmojiCategory(
    val title: String,
    val icon: String,
    val emojis: List<String>,
)

/**
 * Zero-bloat offline Unicode emoji palette for OpenWhispr's built-in emoji picker page.
 */
object EmojiData {
    val categories: List<EmojiCategory> = listOf(
        EmojiCategory(
            title = "Smileys",
            icon = "😊",
            emojis = listOf(
                "😀", "😃", "😄", "😁", "😆", "🥹", "😅", "😂",
                "🤣", "😊", "😇", "🙂", "🙃", "😉", "😌", "😍",
                "🥰", "😘", "😋", "😜", "🤪", "🤨", "🧐", "🤓",
                "😎", "🤩", "🥳", "😏", "😒", "😞", "😔", "😟",
                "😕", "🙁", "😣", "😖", "😫", "😩", "🥺", "😢",
                "😭", "😤", "😠", "😡", "🤯", "😳", "🥵", "🥶",
                "😱", "😨", "🤔", "🫣", "🤫", "🫡", "😴", "🤤",
            ),
        ),
        EmojiCategory(
            title = "Hands",
            icon = "👍",
            emojis = listOf(
                "👍", "👎", "👏", "🙌", "🫶", "🤝", "🙏", "✌️",
                "🤞", "🫰", "🤟", "🤘", "👌", "🤌", "🤏", "👈",
                "👉", "👆", "👇", "☝️", "✋", "🤚", "🖐️", "🖖",
                "👋", "🤙", "💪", "🦾", "✍️", "👀", "🧠", "🗣️",
            ),
        ),
        EmojiCategory(
            title = "Hearts",
            icon = "❤️",
            emojis = listOf(
                "❤️", "🧡", "💛", "💚", "💙", "💜", "🖤", "🤍",
                "🤎", "💔", "❤️‍🔥", "💕", "💞", "💓", "💗", "💖",
                "💘", "💝", "✨", "🌟", "⭐", "💫", "🔥", "💯",
                "🎉", "🎊", "🎈", "🏆", "🎯", "⚡", "🌈", "☀️",
            ),
        ),
        EmojiCategory(
            title = "Objects",
            icon = "💻",
            emojis = listOf(
                "💻", "📱", "⌨️", "🎙️", "🎧", "📷", "🎬", "📝",
                "📌", "📎", "📅", "⏰", "💡", "🔑", "🔒", "🛡️",
                "📦", "✉️", "💬", "🔍", "⚙️", "🧪", "🚀", "✈️",
                "🚗", "🏠", "☕", "🍵", "🍕", "🍔", "🍎", "🎂",
            ),
        ),
        EmojiCategory(
            title = "Nature",
            icon = "🌿",
            emojis = listOf(
                "🌿", "🌱", "🍀", "🌳", "🌲", "🌸", "🌹", "🌻",
                "🌼", "🌷", "🍂", "🍁", "🌊", "🌙", "☁️", "🌧️",
                "❄️", "🌪️", "🐶", "🐱", "🐼", "🦊", "🦁", "🐧",
                "🦋", "🐝", "🐬", "🦉", "🐢", "🦄", "🌍", "🏔️",
            ),
        ),
        EmojiCategory(
            title = "Symbols",
            icon = "✓",
            emojis = listOf(
                "✅", "❌", "⚠️", "❗", "❓", "ℹ️", "➕", "➖",
                "✖️", "➗", "➡️", "⬅️", "⬆️", "⬇️", "↩️", "🔄",
                "▶️", "⏸️", "⏹️", "🎵", "🎶", "🔔", "🔕", "💬",
                "💭", "🔗", "📍", "🏷️", "™️", "©️", "®️", "♾️",
            ),
        ),
    )
}
