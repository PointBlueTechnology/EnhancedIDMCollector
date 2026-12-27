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

package com.pointbluetech.ida.collector.idm.entitlement;

import com.netiq.daas.common.CommonImpl;
import com.netiq.daas.common.DaaSException;
import org.codehaus.jettison.json.JSONObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class ServiceParams {


    /**
     * Constant for view parameter 'search-class'
     */

    private static final String HOST_PARAM = "server";
    private static final String PORT_PARAM = "port";

    private static final String PAGE_SIZE_LIMIT = "page-size-limit";
    private static final String QUERY_EX_MODE = "query-ex";
    private static final String REQUIRE_STATUS = "require-status";
    private static final String SEARCH_CLASS = "dxml-search-class";
    private static final String DRIVER_NAME = "driver-name";
    private static final String ENT_NAME = "entitlement_dn";

    public static final String CERTIFICATE_PARAM = "security-certificate";
    public static final String VALIDATE_CERTIFICATE = "validate-certificate";
    public static final String CUSTOM_QUERY = "custom-query";
    public static final String IDENTITY_MANAGER_ACCOUNT_ID = "idm-account-id";
    public static final String ATTRIBUTE_FOR_ASSOCIATION = "idm-attribute-for-association";

    private int readTimeout =  600;

    /**
     * Idle seconds Identity Governance allows between chunk requests before it
     * abandons a batched collection ({@code chunk-request-ttl}). We read it only
     * so the service can expire its own cached collectors — and their LDAP
     * connections — some time after IG has given up on them.
     */
    private int collectionTtlSecs = 60;

    private String searchClass;

    private String driverName;

    private String entitlementName;
    private String host;
    private int port;
    private int pageSizeLimit;

    private String customQuery;

    private String queryExMode;

    private boolean requireStatus = true;

    //public boolean accountCollection = false;

    public boolean trustAllCerts = true;

    private boolean validateCertificate = false;

    public String serverCertificate;

    public String idmAccountID;

    public String attributeForAssociation;

    static final Logger LOGGER = LoggerFactory.getLogger(ServiceParams.class.getName());


    /**
     * Constructor
     *
     * @param jsonRequest JSON request object
     * @throws DaaSException thrown if errors occur
     */
    public ServiceParams(JSONObject jsonRequest)
            throws DaaSException
    {


        LOGGER.debug("Service Params"+jsonRequest.toString());

//        String collectionClass = CommonImpl.validateRequestParamString(jsonRequest, "collectorType");
//        if(collectionClass != null && collectionClass.equals("ACCOUNT"))
//        {
//            accountCollection = true;
//        }
//        LOGGER.debug("accountCollection: " + accountCollection);

        // MANDATORY parameters
        setSearchClass(CommonImpl.validateServiceParamString(jsonRequest, SEARCH_CLASS));

//        if(searchClass == null || searchClass.isEmpty())
//        {
//            throw new DaaSException("Invalid searchClass", CommonImpl.TYPE_INVALID_PARAMETER, CommonImpl.STATUS_ERROR);
//        }
        LOGGER.debug("searchClass: " + searchClass);

        //TODO: there may be other params for these
        this.setHost(CommonImpl.validateServiceParamString(jsonRequest, HOST_PARAM));
        LOGGER.debug("host: " + host);
        this.setPort(CommonImpl.validateServiceParamInt(jsonRequest, PORT_PARAM).intValue());
        LOGGER.debug("port: " + port);
        this.setEntitlementName(CommonImpl.validateServiceParamString(jsonRequest, ENT_NAME));
        LOGGER.debug("entitlementName: " + entitlementName);
        // Certificate validation is opt-in: "Validate server certificate" (1/0, off by
        // default) in the template. Off keeps trusting any certificate, as before.
        this.validateCertificate = CommonImpl.getServiceParamInt(jsonRequest, VALIDATE_CERTIFICATE, 0).intValue() != 0;
        LOGGER.debug("validateCertificate: " + validateCertificate);
        this.trustAllCerts = !validateCertificate
                && CommonImpl.getServiceParamBoolean(jsonRequest, "trust-all-certs", true);
        LOGGER.debug("trustAllCerts: " + trustAllCerts);
        this.serverCertificate = CommonImpl.getServiceParamString(jsonRequest, CERTIFICATE_PARAM, null);
        LOGGER.debug("serverCertificate: " + serverCertificate);
        this.idmAccountID = CommonImpl.getServiceParamString(jsonRequest,IDENTITY_MANAGER_ACCOUNT_ID, "AcctID");
        LOGGER.debug("idmAccountID: " + idmAccountID);


        this.setPageSizeLimit(CommonImpl.getServiceParamInt(jsonRequest, PAGE_SIZE_LIMIT, 0));
        LOGGER.debug("pageSizeLimit: " + pageSizeLimit);
        this.setReadTimeout(CommonImpl.getServiceParamInt(jsonRequest, "read-timeout-secs", 1).intValue());
        LOGGER.debug("readTimeout: " + readTimeout);

        // Use the DaaS constant rather than a literal so this name cannot drift
        // away from what the service definition declares.
        this.collectionTtlSecs = CommonImpl.getServiceParamInt(jsonRequest, CommonImpl.COLLECTION_TTL, 60).intValue();
        LOGGER.debug("collectionTtlSecs: " + collectionTtlSecs);

        this.customQuery = CommonImpl.getServiceParamString(jsonRequest, CUSTOM_QUERY, null);
        LOGGER.debug("customQuery: " + customQuery);

        // query-ex chunking: auto (use it when the driver advertises support),
        // on (force), or off (always plain <query>). Default auto.
        this.queryExMode = CommonImpl.getServiceParamString(jsonRequest, QUERY_EX_MODE, "auto");
        LOGGER.debug("queryExMode: " + queryExMode);

        // Reject a response that never reports a <status> (1, the default), or
        // accept it (0) for a driver that does not return one.
        this.requireStatus = CommonImpl.getServiceParamInt(jsonRequest, REQUIRE_STATUS, 1).intValue() != 0;
        LOGGER.debug("requireStatus: " + requireStatus);

        setDriverName(CommonImpl.validateServiceParamString(jsonRequest, DRIVER_NAME));
        LOGGER.debug("driverName: " + driverName);


//        if(driverName == null || driverName.isEmpty())
//        {
//            throw new DaaSException("Invalid driverName", CommonImpl.TYPE_INVALID_PARAMETER, CommonImpl.STATUS_ERROR);
//        }

        // OPTIONAL parameters
    }

    private void setEntitlementName(String s) {
        this.entitlementName = s;
    }

    public String getEntitlementName() {
        return entitlementName;
    }

    private void setReadTimeout(int i) {
        this.readTimeout = i;
    }

    private void setDriverName(String driverName) {
        this.driverName = driverName;
    }

    public final String getSearchClass()
    {
        return this.searchClass;
    }

    private void setSearchClass(String searchClass) throws DaaSException
    {

        this.searchClass = searchClass;

    }

    public String getDriverName() {
        return driverName;
    }

    public boolean getValidateCertificate() {
        return validateCertificate;
    }

    public boolean getTrustAllCerts() {
        return trustAllCerts;
    }

    public String getServerCertificate() {
        return serverCertificate;
    }

    public int getReadTimeout() {
        return readTimeout;
    }

    /**
     * @return the configured {@code chunk-request-ttl} in seconds (idle time
     *         Identity Governance allows between chunk requests).
     */
    public int getCollectionTtlSecs() {
        return collectionTtlSecs;
    }

    public void setHost(String host) {
        this.host = host;
    }

    public String getHost() {
        return host;
    }

    public void setPageSizeLimit(int pageSizeLimit) {
        this.pageSizeLimit = pageSizeLimit;
    }

    public int getPageSizeLimit() {
        return pageSizeLimit;
    }

    public void setPort(int port) {
        this.port = port;
    }

    public int getPort() {
        return port;
    }

    public String getCustomQuery() {
        return customQuery;
    }

    /**
     * @return query-ex mode: {@code "auto"} (default, detect from the driver),
     *         {@code "on"} (force query-ex), or {@code "off"} (force plain query).
     */
    public String getQueryExMode() {
        return queryExMode;
    }

    /**
     * @return whether a completed query must report a {@code <status>}; true by
     *         default. See {@link ResultParser#parse}.
     */
    public boolean isStatusRequired() {
        return requireStatus;
    }

    public String getIdmAccountID() {
        return idmAccountID;
    }


    public void setAttributeForAssociation(String attributeForAssociation) {
        this.attributeForAssociation = attributeForAssociation;
    }

    public String getAttributeForAssociation() {
        return attributeForAssociation;
    }
}
