package com.artonad.incident;

/** DECLINED is kept so legacy rows stay readable; new declines send the incident back to REPORTED. */
public enum IncidentStatus { REPORTED, ASSIGNED, ACCEPTED, EN_ROUTE, ON_SCENE, DECLINED, RESOLVED }