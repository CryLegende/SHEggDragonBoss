package org.Cry_Legende.sHEggDragonBoss.config;

/**
 * PV dynamiques d'un boss : {@code base + parNiveauDIle × niveau + parMembre × membres}, ramenés à {@code maxHealth} au plus
 * (0 : pas de maximum). Le maximum garde le boss faisable sur les plus grosses îles : au-delà, des PV en plus ne feraient
 * qu'allonger le combat des joueurs les mieux équipés, que le plafond par coup tient déjà.
 */
public record DynamicStats(boolean enabled, double healthPerIslandLevel, double healthPerIslandMember, double maxHealth) {
}
