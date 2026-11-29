import Link from "next/link";
import type { Post } from "@/lib/db";
import { formatDate } from "@/lib/format";

export function PostCard({ post }: { post: Post }) {
  return (
    <section>
      <h2>
        <Link href={`/blog/${post.slug}`}>{post.title}</Link>
      </h2>
      <small>{formatDate(post.publishedAt)}</small>
    </section>
  );
}
