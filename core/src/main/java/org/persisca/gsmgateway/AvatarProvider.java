package org.persisca.gsmgateway;
/** Called only for an authenticated UC tenant. The returned URL is a private local capability. */
interface AvatarProvider {
    String url(String tenant,String peer,String name,boolean self)throws Exception;
    void revoke(String tenant);
}
