/*
 * Copyright (C) 2024 Pointblue Technology LLC.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.pointbluetech.ida.collector.idm.entitlement.offline;

import com.netiq.daas.common.DaaSException;
import com.pointbluetech.ida.collector.idm.entitlement.Collector;
import com.pointbluetech.ida.collector.idm.entitlement.DirXMLClient;
import com.pointbluetech.ida.collector.idm.entitlement.ResultParser;
import com.pointbluetech.ida.collector.idm.entitlement.ServiceParams;
import org.codehaus.jettison.json.JSONArray;
import org.codehaus.jettison.json.JSONObject;

/**
 * Offline regression test for the collector's query-ex chunking. No engine or
 * LDAP connection required: it exercises the XDS the collector emits
 * ({@link Collector#getQuery}) and the response parsing
 * ({@link ResultParser#getQueryToken}).
 *
 * <p>Run as a plain main (mirrors the other jigs in this package). Prints
 * PASS/FAIL per check and exits non-zero on any failure.
 */
public class QueryExPagingTest {

    private static int fails = 0;

    private static void check(String name, boolean cond) {
        System.out.println((cond ? "PASS " : "FAIL ") + name);
        if (!cond) {
            fails++;
        }
    }

    public static void main(String[] args) throws Exception {
        // --- query-ex document generation ---------------------------------
        String first = new String(Collector.getQuery("user", null, true, 500, null));
        check("first page is <query-ex> with max-result-count",
                first.contains("<query-ex ") && first.contains("max-result-count=\"500\""));
        check("first page carries no <query-token>", !first.contains("<query-token>"));
        check("account collection marker set",
                first.contains("ig-account-collection-query=\"true\""));

        String cont = new String(Collector.getQuery("user", null, true, 500, "TKN-9"));
        check("continuation page injects <query-token>",
                cont.contains("<query-token>TKN-9</query-token>"));

        String legacy = new String(Collector.getQuery("group", null, false, 0, null));
        check("page-size 0 emits legacy plain <query>",
                legacy.contains("<query ") && !legacy.contains("query-ex"));

        String custom = "<nds><input><query-ex class-name=\"user\" max-result-count=\"100\">"
                + "<search-class class-name=\"user\"/></query-ex></input></nds>";
        String customCont = new String(Collector.getQuery("user", custom, false, 100, "CT-1"));
        check("custom query continuation splices token before </query-ex>",
                customCont.contains("<query-token>CT-1</query-token></query-ex>"));

        // --- response parsing: token extraction ----------------------------
        ServiceParams sp = serviceParams();

        String paged = "<nds><output>"
                + "<instance class-name=\"user\" src-dn=\"u1\"><association>A1</association></instance>"
                + "<instance class-name=\"user\" src-dn=\"u2\"><association>A2</association></instance>"
                + "<query-token>PAGE-TOKEN-42</query-token></output></nds>";
        ResultParser p1 = new ResultParser();
        JSONArray r1 = p1.parse(paged, sp);
        check("parser returns the page's instances", r1.length() == 2);
        check("parser captures the <query-token>", "PAGE-TOKEN-42".equals(p1.getQueryToken()));

        String oneUnassociated = "<nds><output>"
                + "<instance class-name=\"user\" src-dn=\"u1\"><association>A1</association></instance>"
                + "<instance class-name=\"user\" src-dn=\"u2\"></instance>"
                + "<status level=\"success\"/></output></nds>";
        JSONArray r3 = new ResultParser().parse(oneUnassociated, sp);
        check("an instance without <association> does not get the previous one's",
                "A1".equals(r3.getJSONObject(0).optString("association"))
                        && !r3.getJSONObject(1).has("association"));

        String complete = "<nds><output>"
                + "<instance class-name=\"user\" src-dn=\"u1\"><association>A1</association></instance>"
                + "<status level=\"success\" event-id=\"IG:query\"/></output></nds>";
        ResultParser p2 = new ResultParser();
        p2.parse(complete, sp);
        check("no <query-token> yields null (collection complete)", p2.getQueryToken() == null);

        // --- partial results: instances followed by a driver error -----------
        // The AD driver returns the instances it read before failing, then an
        // error status, all in one document. That must fail the collection.
        String driverError = "Invalid Range Attribute Format. '' Offending attributeName 'supportedSASLMechanisms'";
        String partial = "<nds><output>"
                + "<instance class-name=\"group\" src-dn=\"g1\"><association>A1</association></instance>"
                + "<status level=\"error\" type=\"driver-general\" text1=\"parse\" event-id=\"IG:query\">"
                + driverError + "</status></output></nds>";
        String failure = null;
        try {
            new ResultParser().parse(partial, sp);
        } catch (DaaSException e) {
            failure = String.valueOf(e.getLocalizedMessage());
        }
        check("instances followed by an error status fail the collection", failure != null);
        check("failure carries the driver's error text", failure != null && failure.contains(driverError));

        // --- missing status: a driver policy vetoed the error status ---------
        String noStatus = "<nds><output>"
                + "<instance class-name=\"group\" src-dn=\"g1\"><association>A1</association></instance>"
                + "</output></nds>";
        failure = null;
        try {
            new ResultParser().parse(noStatus, sp);
        } catch (DaaSException e) {
            failure = String.valueOf(e.getLocalizedMessage());
        }
        check("response with no status fails the collection",
                failure != null && failure.contains("no <status>"));

        failure = null;
        try {
            new ResultParser().parse("<nds><output/></nds>", sp);
        } catch (DaaSException e) {
            failure = String.valueOf(e.getLocalizedMessage());
        }
        check("empty response with no status fails the collection", failure != null);

        check("require-status=0 accepts a response with no status",
                new ResultParser().parse(noStatus, serviceParams("0")).length() == 1);
        check("require-status=1 is the explicit form of the default",
                serviceParams("1").isStatusRequired() && sp.isStatusRequired());

        // --- driver capability detection (auto mode) -----------------------
        String idSupported = "<nds><output>"
                + "<instance class-name=\"__driver_identification_class__\">"
                + "<attr attr-name=\"driver-id\"><value>PBClaimsCenter</value></attr>"
                + "<attr attr-name=\"query-ex-supported\"><value>true</value></attr>"
                + "</instance></output></nds>";
        check("detects query-ex-supported=true", DirXMLClient.parseQueryExSupported(idSupported));

        String idFalse = idSupported.replace("<value>true</value>", "<value>false</value>");
        check("respects query-ex-supported=false", !DirXMLClient.parseQueryExSupported(idFalse));

        String idAbsent = "<nds><output>"
                + "<instance class-name=\"__driver_identification_class__\">"
                + "<attr attr-name=\"driver-id\"><value>LegacyDriver</value></attr>"
                + "</instance></output></nds>";
        check("absent attribute -> not supported", !DirXMLClient.parseQueryExSupported(idAbsent));

        System.out.println(fails == 0 ? "\nALL PASS" : "\n" + fails + " FAILED");
        if (fails != 0) {
            System.exit(1);
        }
    }

    /** Minimal valid ServiceParams (DaaS service-parms name/value/data-type array). */
    private static ServiceParams serviceParams() throws Exception {
        return serviceParams(null);
    }

    private static ServiceParams serviceParams(String requireStatus) throws Exception {
        JSONArray parms = new JSONArray();
        String[][] kv = {
                {"dxml-search-class", "user"},
                {"server", "localhost"},
                {"port", "636"},
                {"entitlement_dn", "cn=ent"},
                {"driver-name", "cn=driver"}
        };
        for (String[] pair : kv) {
            JSONObject pv = new JSONObject();
            pv.put("name", pair[0]);
            pv.put("value", pair[1]);
            pv.put("data-type", "string");
            parms.put(pv);
        }
        if (requireStatus != null) {
            JSONObject pv = new JSONObject();
            pv.put("name", "require-status");
            pv.put("value", requireStatus);
            pv.put("data-type", "numeric");
            parms.put(pv);
        }
        JSONObject cfg = new JSONObject();
        cfg.put("service-parms", parms);
        return new ServiceParams(cfg);
    }
}
