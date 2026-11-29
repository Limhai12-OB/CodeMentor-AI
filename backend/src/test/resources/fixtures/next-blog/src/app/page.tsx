import { getPosts } from "@/lib/db";
import { PostCard } from "@/components/PostCard";

export default async function HomePage() {
  const posts = await getPosts();
  return (
    <main>
      <h1>Blog</h1>
      {posts.map((post) => (
        <PostCard key={post.slug} post={post} />
      ))}
    </main>
  );
}
