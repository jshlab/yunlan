package com.jzo2o.api.customer;

import com.jzo2o.api.customer.dto.response.AddressBookResDTO;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

@FeignClient(contextId = "customerAddressBook",value = "jzo2o-customer" ,path ="/customer/inner/addressBook" )
public interface AddressBookApi {
    @GetMapping("/{id}")
    public AddressBookResDTO detail( @PathVariable("id") Long id);
}
