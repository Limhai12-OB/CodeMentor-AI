/** In-memory todo storage. */
class TodoStore {
  constructor() {
    this.items = [];
    this.nextId = 1;
  }

  all() {
    return [...this.items];
  }

  open() {
    return this.items.filter((t) => !t.done);
  }

  add(fields) {
    const todo = { id: this.nextId++, done: false, ...fields };
    this.items.push(todo);
    return todo;
  }

  remove(id) {
    const before = this.items.length;
    this.items = this.items.filter((t) => t.id !== id);
    return this.items.length < before;
  }

  complete(id) {
    const todo = this.items.find((t) => t.id === id);
    if (todo) todo.done = true;
    return todo;
  }
}

const store = new TodoStore();

module.exports = { TodoStore, store };
