package com.jobhunt.sourcing.source.alerts;

/**
 * One job as an alert email shows it.
 * @param externalId the job's id at the site
 * @param url the job's canonical page at the site, never fetched
 * @param title the title, as shown
 * @param company the company, as shown
 * @param location the location, as shown
 */
record AlertJob(String externalId, String url, String title, String company, String location) {
}
