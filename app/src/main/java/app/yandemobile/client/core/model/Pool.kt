package app.yandemobile.client.core.model

data class Pool(
    val id: Long,
    val name: String,
    val description: String,
    val postCount: Int,
    val isActive: Boolean,
    val isPublic: Boolean,
    /** Only populated when a single pool is loaded. */
    val posts: List<Post> = emptyList(),
)

data class WikiPage(
    val id: Long,
    val title: String,
    val body: String,
    val updatedAt: Long,
)
