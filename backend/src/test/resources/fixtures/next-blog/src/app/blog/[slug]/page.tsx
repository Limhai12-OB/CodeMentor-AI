import { notFound } from "next/navigation";
import { getPost } from "@/lib/db";
import { formatDate } from "@/lib/format";
import { LikeButton } from "@/components/LikeButton";

export default async function PostPage({ params }: { params: Promise<{ slug: string }> }) {
  const { slug } = await params;
  const post = await getPost(slug);
  if (!post) notFound();
  return (
    <article>
      <h1>{post.title}</h1>
      <p>{formatDate(post.publishedAt)}</p>
      <p>{post.body}</p>
      <LikeButton slug={post.slug} />
    </article>
  );
}
