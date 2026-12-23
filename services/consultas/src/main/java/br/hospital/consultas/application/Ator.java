package br.hospital.consultas.application;

import br.hospital.consultas.domain.Papel;

/** Quem faz a leitura: o sub do token e o papel de maior privilégio dele. */
public record Ator(String sub, Papel papel) {
}
