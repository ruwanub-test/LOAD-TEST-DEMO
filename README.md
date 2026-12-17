# Spring Boot Microservices Load Testing with JMeter

This repository contains a sample Spring Boot microservices application developed to demonstrate load testing of encrypted API requests using **Apache JMeter**.

The sample application includes a Eureka Discovery Server and an API Gateway, designed to simulate the request and response encryption flow used in our banking API Gateway.

## Application Overview

The API Gateway handles request decryption and response encryption, following the same approach used in our banking application.

The request/response flow works as follows:

1. JMeter sends an encrypted API request to the API Gateway.
2. The API Gateway decrypts the incoming request.
3. The decrypted request is forwarded to the appropriate microservice.
4. The microservice processes the request and returns the response to the API Gateway.
5. The API Gateway encrypts the response before sending it back to JMeter.
6. JMeter decrypts the encrypted response and extracts the actual response data.

This approach ensures that load testing covers the complete encryption and decryption process, closely simulating the communication flow between the Apay Mobile Banking App and the banking backend services.

## Spring Boot Applications

This repository consists of the following Spring Boot applications:

| Application | Description |
|---|---|
| `spring-security-asymmetric-encryption` | Contains sample REST APIs (TODO example) with asymmetric encryption support. |
| `todo-api-gateway` | API Gateway responsible for decrypting incoming requests, routing them to the appropriate microservices, and encrypting outgoing responses. |
| `todo-discovery-server` | Eureka Discovery Server responsible for service registration and discovery. |

## JMeter Setup and Load Testing

### 1. Download and Install Apache JMeter

Download and install Apache JMeter from the official website:

https://jmeter.apache.org/download_jmeter.cgi

### 2. Import the JMeter Test Plan

Import the provided `.jmx` test plan file into Apache JMeter.

The JMX file contains the required Groovy scripts to handle:

- Request encryption before sending requests to the API Gateway.
- Response decryption after receiving responses from the API Gateway.

These scripts allow JMeter to simulate the same encrypted communication flow used by the Apay Mobile Banking App.

### 3. Configure and Execute Load Tests

Once the JMX test plan is imported, configure the required test parameters in JMeter.

You can perform load testing with different configurations, including:

- Number of requests.
- Number of concurrent users (threads).
- Ramp-up period.
- Test duration.

  ![JMeter Load Test Configuration](images/config-load-test.png)

Execute the test plan to evaluate the performance of the Spring Boot microservices architecture, including the encryption and decryption overhead introduced by the API Gateway.

