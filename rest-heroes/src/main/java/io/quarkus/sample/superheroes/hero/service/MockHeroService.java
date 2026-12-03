package io.quarkus.sample.superheroes.hero.service;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import io.quarkus.arc.properties.IfBuildProperty;
import io.quarkus.logging.Log;
import io.quarkus.sample.superheroes.hero.Hero;
import io.quarkus.sample.superheroes.hero.mapping.HeroFullUpdateMapper;
import io.quarkus.sample.superheroes.hero.mapping.HeroPartialUpdateMapper;
import io.quarkus.sample.superheroes.hero.repository.HeroRepository;

import io.smallrye.mutiny.Uni;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Alternative;
import jakarta.annotation.Priority;

/**
 * In-memory {@link HeroService} for JSON serialization/deserialization
 * benchmarking: eliminates Postgres and Hibernate Reactive from the request
 * path so the measured cost is REST + JSON only.
 *
 * <p>Opt-in at build time: {@code heroes.mock-db=true} in
 * application.properties (or {@code -Dheroes.mock-db=true} at build).
 * Seeds the same 100 heroes as {@code import.sql}. Write operations
 * (create/replace/patch/delete) mutate the in-memory map. Identical code
 * runs on both the Jackson and jjq benchmark branches.</p>
 */
@Alternative
@Priority(1)
@IfBuildProperty(name = "heroes.mock-db", stringValue = "true")
@ApplicationScoped
public class MockHeroService extends HeroService {

  private static final int HERO_COUNT = 100;
  private final Map<Long, Hero> heroes = new ConcurrentHashMap<>();
  private final AtomicLong idCounter = new AtomicLong(0);

  public MockHeroService() {
    super(null, null, null, null);
    seedHeroes();
    Log.infof("MockHeroService seeded %d heroes", HERO_COUNT);
  }

  public MockHeroService(HeroRepository heroRepository,
      jakarta.validation.Validator validator,
      HeroPartialUpdateMapper heroPartialUpdateMapper,
      HeroFullUpdateMapper heroFullUpdateMapper) {
    super(heroRepository, validator, heroPartialUpdateMapper, heroFullUpdateMapper);
    seedHeroes();
    Log.infof("MockHeroService seeded %d heroes", HERO_COUNT);
  }

  // Seed with the real rest-heroes data (initialize-tables.sql exported as
  // tab-separated values): 100 heroes, ~81 KB of JSON per response, powers
  // averaging ~600 chars — the payload shape production deployments serve.
  private void seedHeroes() {
    try (var in = MockHeroService.class.getResourceAsStream("/rest-heroes-100.tsv");
         var r = new java.io.BufferedReader(new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8))) {
      long count = 0;
      for (String line; (line = r.readLine()) != null; ) {
        if (line.startsWith("#") || line.isBlank()) {
          continue;
        }
        String[] f = line.split("\t", -1);
        var hero = new Hero();
        hero.setId(Long.parseLong(f[0]));
        hero.setName(f[1]);
        hero.setOtherName(f[2]);
        hero.setLevel(Integer.parseInt(f[3]));
        hero.setPicture(f[4]);
        hero.setPowers(f[5]);
        heroes.put(hero.getId(), hero);
        count++;
      }
      idCounter.set(count);
    } catch (Exception e) {
      throw new RuntimeException("Failed to load rest-heroes-100.tsv", e);
    }
  }

  @Override
  public Uni<Hero> findRandomHero() {
    var ids = heroes.keySet().stream().toList();
    if (ids.isEmpty()) return Uni.createFrom().nullItem();
    var randomId = ids.get(java.util.concurrent.ThreadLocalRandom.current().nextInt(ids.size()));
    return Uni.createFrom().item(heroes.get(randomId));
  }

  @Override
  public Uni<List<Hero>> findAllHeroes() {
    return Uni.createFrom().item(List.copyOf(heroes.values()));
  }

  @Override
  public Uni<List<Hero>> findAllHeroesHavingName(String name) {
    var lower = name.toLowerCase();
    var matching = heroes.values().stream()
        .filter(h -> h.getName() != null && h.getName().toLowerCase().contains(lower))
        .toList();
    return Uni.createFrom().item(matching);
  }

  @Override
  public Uni<Hero> findHeroById(Long id) {
    return Uni.createFrom().item(heroes.get(id));
  }

  @Override
  public Uni<Hero> persistHero(Hero hero) {
    var id = idCounter.incrementAndGet();
    hero.setId(id);
    heroes.put(id, hero);
    return Uni.createFrom().item(hero);
  }

  @Override
  public Uni<Hero> replaceHero(Hero hero) {
    var existing = heroes.get(hero.getId());
    if (existing == null) return Uni.createFrom().nullItem();
    heroes.put(hero.getId(), hero);
    return Uni.createFrom().item(hero);
  }

  @Override
  public Uni<Hero> partialUpdateHero(Hero hero) {
    var existing = heroes.get(hero.getId());
    if (existing == null) return Uni.createFrom().nullItem();
    if (hero.getName() != null) existing.setName(hero.getName());
    if (hero.getOtherName() != null) existing.setOtherName(hero.getOtherName());
    if (hero.getLevel() != null) existing.setLevel(hero.getLevel());
    if (hero.getPicture() != null) existing.setPicture(hero.getPicture());
    if (hero.getPowers() != null) existing.setPowers(hero.getPowers());
    return Uni.createFrom().item(existing);
  }

  @Override
  public Uni<Void> replaceAllHeroes(List<Hero> newHeroes) {
    heroes.clear();
    long id = 0;
    for (Hero h : newHeroes) {
      h.setId(++id);
      heroes.put(h.getId(), h);
    }
    idCounter.set(id);
    return Uni.createFrom().voidItem();
  }

  @Override
  public Uni<Void> deleteAllHeroes() {
    heroes.clear();
    idCounter.set(0);
    return Uni.createFrom().voidItem();
  }

  @Override
  public Uni<Void> deleteHero(Long id) {
    heroes.remove(id);
    return Uni.createFrom().voidItem();
  }
}
