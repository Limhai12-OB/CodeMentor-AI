export interface Post {
  slug: string;
  title: string;
  body: string;
  publishedAt: string;
}

const posts: Post[] = [
  { slug: "hello-world", title: "Hello world", body: "First post.", publishedAt: "2026-11-01" },
  { slug: "app-router", title: "Using the App Router", body: "Layouts and pages.", publishedAt: "2026-11-15" },
];

/** All posts, newest first. */
export async function getPosts(): Promise<Post[]> {
  return [...posts].sort((a, b) => b.publishedAt.localeCompare(a.publishedAt));
}

export async function getPost(slug: string): Promise<Post | undefined> {
  return posts.find((p) => p.slug === slug);
}

export async function createPost(input: Omit<Post, "publishedAt">): Promise<Post> {
  const post = { ...input, publishedAt: new Date().toISOString().slice(0, 10) };
  posts.push(post);
  return post;
}
