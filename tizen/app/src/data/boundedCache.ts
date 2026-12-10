// Port of android/.../data/BoundedCache.kt: keeps the [max] entries used last.
export class BoundedCache<K, V> {
  private readonly map = new Map<K, V>()

  constructor(private readonly max: number) {}

  get(key: K): V | undefined {
    if (!this.map.has(key)) return undefined
    const v = this.map.get(key) as V
    this.map.delete(key)
    this.map.set(key, v)
    return v
  }

  set(key: K, value: V): void {
    this.map.delete(key)
    this.map.set(key, value)
    while (this.map.size > this.max) this.map.delete(this.map.keys().next().value as K)
  }

  has(key: K): boolean {
    return this.map.has(key)
  }

  getOrPut(key: K, make: () => V): V {
    if (this.map.has(key)) return this.get(key) as V
    const v = make()
    this.set(key, v)
    return v
  }

  get size(): number {
    return this.map.size
  }
}
